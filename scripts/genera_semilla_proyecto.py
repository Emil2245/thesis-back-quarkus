#!/usr/bin/env python3
"""Genera la semilla de un proyecto de ejemplo ya cargado y verificado en una base local (plan 055).

    python3 scripts/genera_semilla_proyecto.py LICO-UPEC-2026-004 2 \\
        --psql "docker exec -i mi-postgres psql -U propuestas -d propuestas" \\
        > semillas/02-lico-upec-2026-004.sql

Solo lee la base (transacción READ ONLY). La salida depende únicamente de los datos: no lleva fechas ni
ids internos, y los public_id salen del número de la semilla y del orden de cada fila. Copia los importes
tal como están guardados. Si el proyecto no cumple lo que la salida compacta da por supuesto, se detiene.
"""

import argparse
import json
import shlex
import subprocess
import sys
from decimal import Decimal

SECCIONES = ["EQUIPO", "MANO_OBRA", "MATERIAL", "TRANSPORTE"]
PARAMETROS = """porcentaje_herramienta_menor porcentaje_indirecto iva moneda mostrar_secciones_vacias
    sufijos_seccion_activos mostrar_subtotales_seccion mostrar_subtotales_pie mostrar_nombre_proyecto_header
    enumerar_apus mensaje_footer modo_codigo_rubro ci_individual_habilitado redondeo_costo_hora
    redondeo_costo_fila redondeo_subtotales redondeo_costo_directo redondeo_costo_indirecto
    redondeo_precio_unitario redondeo_renglon redondeo_empates""".split()
PROYECTO = """nombre_proyecto codigo descripcion anio fecha_inicio plazo_ejecucion plazo_unidad
    direccion_institucional subdireccion_institucional titulo_et_1 titulo_et_2""".split()

a = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
a.add_argument("codigo", help="código del proyecto en la base")
a.add_argument("numero", type=int, help="número de la semilla: el de su archivo")
a.add_argument("--psql", required=True, help="orden de psql con su conexión")
a.add_argument("--cuenta", default="", help="correo del dueño, si varios proyectos tienen ese código")
a.add_argument("--sin-firmantes", action="store_true", help="omite los firmantes; sin esto se detiene si hay")
args = a.parse_args()


def exigir(condicion, mensaje):
    if not condicion:
        sys.exit(f"No se puede generar la semilla: {mensaje}")


def leer(sql):
    """Filas como diccionarios; los números quedan en Decimal con los decimales guardados."""
    r = subprocess.run(
        [*shlex.split(args.psql), "-qAtX", "-v", "ON_ERROR_STOP=1", "-v", f"codigo={args.codigo}",
         "-v", f"cuenta={args.cuenta}"],
        input=f"BEGIN READ ONLY;\nSELECT row_to_json(t) FROM ({sql}) t;\nCOMMIT;\n",
        capture_output=True,
        text=True,
    )
    exigir(r.returncode == 0, r.stderr)
    return [json.loads(linea, parse_float=Decimal) for linea in r.stdout.splitlines()]


def lit(v):
    if v is None:
        return "NULL"
    if isinstance(v, bool):
        return "TRUE" if v else "FALSE"
    if isinstance(v, int):
        return str(v)
    if isinstance(v, Decimal):
        s = format(v, "f")
        return s.rstrip("0").rstrip(".") if "." in s else s
    if isinstance(v, dict):
        v = json.dumps(dict(sorted(v.items(), key=lambda p: int(p[0]))), separators=(",", ":"))
    return "'" + v.replace("'", "''") + "'"


def valores(filas):
    return ",\n".join("(" + ",".join(map(lit, f)) + ")" for f in filas)


def numerar(filas):
    return {f["id"]: n for n, f in enumerate(filas, 1)}


# --- Lectura ---------------------------------------------------------------------------------------

proyectos = leer(
    "SELECT p.* FROM proyecto p JOIN usuario u ON u.id = p.usuario_id "
    "WHERE p.codigo = :'codigo' AND (:'cuenta' = '' OR lower(u.email) = lower(:'cuenta'))"
)
exigir(len(proyectos) == 1, f"hay {len(proyectos)} proyectos con el código {args.codigo}")
proyecto = proyectos[0]
P = proyecto["id"]
exigir(proyecto["logo"] is None, "el proyecto tiene logo")
exigir(
    args.sin_firmantes or not leer(f"SELECT 1 FROM firmante WHERE proyecto_id = {P}"),
    "tiene firmantes, que pueden ser personas reales; con --sin-firmantes se omiten",
)
exigir(not leer(f"SELECT 1 FROM recalculo_pendiente WHERE proyecto_id = {P}"), "tiene un recálculo pendiente")
parametros = leer(f"SELECT * FROM parametros_proyecto WHERE proyecto_id = {P}")[0]

presupuestos = leer(f"SELECT * FROM presupuesto WHERE proyecto_id = {P} ORDER BY version")
exigir([p["version"] for p in presupuestos] == list(range(1, len(presupuestos) + 1)), "versiones no correlativas")
version = {p["id"]: p["version"] for p in presupuestos}
VERSIONES = f"(SELECT id FROM presupuesto WHERE proyecto_id = {P})"
for tabla in ("presupuesto_rubro", "cronograma_actividad", "descuento_global_snapshot", "presupuesto_descuento_global"):
    exigir(not leer(f"SELECT 1 FROM {tabla} WHERE presupuesto_id IN {VERSIONES}"), f"usa la tabla {tabla}")

INSUMOS = f"SELECT i.* FROM insumo i JOIN base_insumos b ON b.id = i.base_id WHERE b.proyecto_id = {P}"
insumos = leer(INSUMOS + " ORDER BY i.id")
por_insumo = {i["id"]: i for i in insumos}
capitulos = leer(f"SELECT * FROM capitulo WHERE presupuesto_id IN {VERSIONES} ORDER BY id")
n_capitulo = numerar(capitulos)
cronogramas = {c["presupuesto_id"]: c for c in leer(f"SELECT * FROM cronograma WHERE presupuesto_id IN {VERSIONES}")}
exigir(set(cronogramas) == set(version), "hay versiones sin cronograma")

# En el orden de los rubros; al copiar una versión, los APU pueden quedar en otro.
apus = leer(f"SELECT a.* FROM apu a JOIN rubro r ON r.apu_id = a.id WHERE a.presupuesto_id IN {VERSIONES} ORDER BY r.id")
n_apu = numerar(apus)
APUS = f"(SELECT id FROM apu WHERE presupuesto_id IN {VERSIONES})"
rubros = {r["apu_id"]: r for r in leer(f"SELECT * FROM rubro WHERE apu_id IN {APUS} ORDER BY id")}
sueltos = leer(f"SELECT 1 FROM apu WHERE id IN {APUS} AND id NOT IN (SELECT apu_id FROM rubro)")
exigir(not sueltos, "hay APU sin rubro")
actividades = {
    x["rubro_id"]: x
    for x in leer(f"SELECT * FROM actividad WHERE rubro_id IN (SELECT id FROM rubro WHERE apu_id IN {APUS}) ORDER BY id")
}
exigir(set(actividades) == {r["id"] for r in rubros.values()}, "hay rubros sin actividad")
secciones = leer(f"SELECT * FROM apu_seccion WHERE apu_id IN {APUS} ORDER BY id")
primera = min(s["orden"] for s in secciones)  # Las secciones empiezan en 1; en Tulcán, en 0.
subtotales = {}
for s in secciones:
    exigir(s["orden"] == SECCIONES.index(s["tipo"]) + primera, f"orden de sección distinto en el APU {s['apu_id']}")
    subtotales.setdefault(s["apu_id"], {})[s["tipo"]] = s["subtotal"]
seccion = {s["id"]: s for s in secciones}
detalles = leer(f"SELECT * FROM apu_detalle WHERE seccion_id IN (SELECT id FROM apu_seccion WHERE apu_id IN {APUS})")
detalles.sort(key=lambda d: (n_apu[seccion[d["seccion_id"]]["apu_id"]], seccion[d["seccion_id"]]["orden"], d["orden"], d["id"]))

# --- Filas -----------------------------------------------------------------------------------------

filas_apu = []
for x in apus:
    r, sub = rubros[x["id"]], subtotales[x["id"]]
    act = actividades[r["id"]]
    exigir(list(sub) == SECCIONES, f"el APU {x['codigo']} no tiene las cuatro secciones")
    exigir(x["especificacion_tecnica"] is None and x["porcentaje_descuento"] == 0, f"APU {x['codigo']}: campos extra")
    for campo in ("descripcion", "unidad", "precio_unitario"):
        exigir(r[campo] == x[campo], f"el rubro del APU {x['codigo']} difiere en {campo}")
    exigir(act["cronograma_id"] == cronogramas[x["presupuesto_id"]]["id"], f"APU {x['codigo']}: cronograma ajeno")
    con_partida = act["avance_partida"] is not None
    partida = [act["peso_partida"], act["avance_partida"]]
    if partida == [act["peso_ponderado"], act["avance_por_periodo"]]:
        partida = [None, None]
    filas_apu.append([
        n_apu[x["id"]], version[x["presupuesto_id"]], x["codigo"], x["descripcion"], x["unidad"],
        x["porcentaje_indirecto"], x["porcentaje_herramienta_menor"], *(sub[s] for s in SECCIONES),
        x["costo_directo"], x["costo_indirecto"], x["costo_total"], x["precio_unitario"],
        n_capitulo[r["capitulo_id"]], r["item"], r["cantidad"], r["precio_total"],
        act["peso_ponderado"], act["avance_por_periodo"], con_partida, *partida,
        None if r["codigo"] == x["codigo"] else r["codigo"],
    ])  # fmt: skip

filas_detalle = []
for n, d in enumerate(detalles, 1):
    s = seccion[d["seccion_id"]]
    i = por_insumo.get(d["insumo_id"])
    exigir((i is None) == d["es_herramienta_menor"], f"detalle {d['id']}: insumo de otra base o ausente")
    propio, ajeno = d["tarifa_jornal"], d["precio_unitario_tarifa"]
    if s["tipo"] in ("MATERIAL", "TRANSPORTE"):
        propio, ajeno = ajeno, propio
    exigir(ajeno is None, f"detalle {d['id']}: precio propio en la columna de otra sección")
    exigir(d["unidad"] == (i and i["unidad"]), f"detalle {d['id']}: unidad distinta de la del insumo")
    descripcion = None if i and i["descripcion"] == d["descripcion"] else d["descripcion"]
    filas_detalle.append([
        n, n_apu[s["apu_id"]], SECCIONES.index(s["tipo"]) + 1, d["orden"], i and i["codigo"], d["cantidad"], d["costo_hora"],
        d["rendimiento"], d["costo"], descripcion, propio,
    ])  # fmt: skip

filas_presupuesto = [
    [p["version"], p["es_vigente"], version.get(p["origen_id"]), p["notas"], p["porcentaje_indirecto"], p["total"],
     *(cronogramas[p["id"]][c] for c in ("unidad_tiempo", "numero_periodos", "total_general_revisado",
                                         "presupuesto_fingerprint_revisado"))]
    for p in presupuestos
]  # fmt: skip
filas_capitulo = [
    [n_capitulo[c["id"]], version[c["presupuesto_id"]], n_capitulo.get(c["parent_id"]), c["item"], c["descripcion"],
     c["orden"], c["total"]]
    for c in capitulos
]  # fmt: skip
filas_insumo = [
    [n, i["codigo"], i["tipo"], i["descripcion"], i["unidad"], i["precio_unitario"]] for n, i in enumerate(insumos, 1)
]

# --- Salida ----------------------------------------------------------------------------------------

print(f"""\
-- Semilla {args.numero}: proyecto de ejemplo {args.codigo} (plan 055).
-- Generado por scripts/genera_semilla_proyecto.py; no editar a mano. Lo carga scripts/cargar-ejemplos.sh.
-- Datos publicados en el portal de compras públicas, sin personas ni oferentes. Los importes son los que
-- calculó y guardó el sistema. La cuenta dueña llega en el parámetro de sesión ejemplos.cuenta.

DO $semilla$
DECLARE
  _correo TEXT := current_setting('ejemplos.cuenta');
  _cuenta usuario%ROWTYPE;
BEGIN

-- El bloqueo hace esperar a otra carga simultánea, que después encuentra el ejemplo y no lo repite.
SELECT * INTO _cuenta FROM usuario WHERE lower(email) = lower(_correo) FOR NO KEY UPDATE;
IF NOT FOUND THEN
  RAISE EXCEPTION 'La cuenta % no existe', _correo;
ELSIF _cuenta.rol <> 'SUPER_ADMIN' THEN
  RAISE EXCEPTION 'La cuenta % no es SUPER_ADMIN', _correo;
ELSIF NOT _cuenta.activo THEN
  RAISE EXCEPTION 'La cuenta % está desactivada', _correo;
END IF;

-- Identificadores fijos: tabla (dos dígitos) y número de fila.
CREATE OR REPLACE FUNCTION pg_temp.semilla_id(tabla INT, n INT) RETURNS UUID LANGUAGE sql IMMUTABLE AS
$$ SELECT ('0192f6c4-7c8a-7abc-8{args.numero:03d}-' || lpad(tabla::text, 2, '0') || lpad(n::text, 10, '0'))::uuid $$;

IF EXISTS (SELECT 1 FROM proyecto WHERE public_id = pg_temp.semilla_id(1, 1)
    OR (usuario_id = _cuenta.id AND codigo = {lit(args.codigo)})) THEN
  RAISE NOTICE '%: ya estaba; no se toca', {lit(args.codigo)};
  RETURN;
END IF;

INSERT INTO proyecto (public_id, usuario_id, estado, disponible_para_copiar, {", ".join(PROYECTO)})
SELECT pg_temp.semilla_id(1, 1), _cuenta.id, 'FINALIZADO', TRUE,
  {", ".join(lit(proyecto[c]) + ("::date" if c == "fecha_inicio" else "") for c in PROYECTO)};

INSERT INTO parametros_proyecto (proyecto_id, {", ".join(PARAMETROS)})
SELECT id, {", ".join(lit(parametros[c]) for c in PARAMETROS)}
FROM proyecto WHERE public_id = pg_temp.semilla_id(1, 1);

INSERT INTO base_insumos (public_id, nombre, tipo, proyecto_id)
SELECT pg_temp.semilla_id(2, 1), 'Insumos del proyecto #' || id, 'PROYECTO', id
FROM proyecto WHERE public_id = pg_temp.semilla_id(1, 1);

INSERT INTO insumo (public_id, base_id, codigo, tipo, descripcion, unidad, precio_unitario)
SELECT pg_temp.semilla_id(3, v.n), b.id, v.codigo, v.tipo, v.descripcion, v.unidad, v.precio
FROM (VALUES
{valores(filas_insumo)}
) v(n, codigo, tipo, descripcion, unidad, precio)
JOIN base_insumos b ON b.public_id = pg_temp.semilla_id(2, 1)
ORDER BY v.n;

CREATE TEMP TABLE semilla_presupuesto (
  version INT, vigente BOOLEAN, origen INT, notas TEXT, ci NUMERIC, total NUMERIC,
  unidad_tiempo TEXT, periodos INT, total_revisado NUMERIC, huella TEXT
) ON COMMIT DROP;
INSERT INTO semilla_presupuesto VALUES
{valores(filas_presupuesto)};

INSERT INTO presupuesto (public_id, proyecto_id, version, es_vigente, notas, porcentaje_indirecto, total)
SELECT pg_temp.semilla_id(4, v.version), p.id, v.version, v.vigente, v.notas, v.ci, v.total
FROM semilla_presupuesto v
JOIN proyecto p ON p.public_id = pg_temp.semilla_id(1, 1)
ORDER BY v.version;

UPDATE presupuesto p SET origen_id = o.id
FROM semilla_presupuesto v
JOIN presupuesto o ON o.public_id = pg_temp.semilla_id(4, v.origen)
WHERE p.public_id = pg_temp.semilla_id(4, v.version);

INSERT INTO cronograma (public_id, presupuesto_id, unidad_tiempo, numero_periodos, total_general_revisado,
  fecha_revision, presupuesto_fingerprint_revisado)
SELECT pg_temp.semilla_id(9, v.version), p.id, v.unidad_tiempo, v.periodos, v.total_revisado,
  CASE WHEN v.huella IS NOT NULL THEN now() END, v.huella
FROM semilla_presupuesto v
JOIN presupuesto p ON p.public_id = pg_temp.semilla_id(4, v.version)
ORDER BY v.version;

CREATE TEMP TABLE semilla_capitulo (
  n INT, version INT, padre INT, item TEXT, descripcion TEXT, orden INT, total NUMERIC
) ON COMMIT DROP;
INSERT INTO semilla_capitulo VALUES
{valores(filas_capitulo)};

INSERT INTO capitulo (public_id, presupuesto_id, item, descripcion, orden, total)
SELECT pg_temp.semilla_id(5, v.n), p.id, v.item, v.descripcion, v.orden, v.total
FROM semilla_capitulo v
JOIN presupuesto p ON p.public_id = pg_temp.semilla_id(4, v.version)
ORDER BY v.n;

UPDATE capitulo c SET parent_id = padre.id
FROM semilla_capitulo v
JOIN capitulo padre ON padre.public_id = pg_temp.semilla_id(5, v.padre)
WHERE c.public_id = pg_temp.semilla_id(5, v.n);

-- Una fila por APU, con sus cuatro subtotales, su rubro y su actividad.
CREATE TEMP TABLE semilla_apu (
  n INT PRIMARY KEY, version INT, codigo TEXT, descripcion TEXT, unidad TEXT, ci NUMERIC, hm NUMERIC,
  equipo NUMERIC, mano_obra NUMERIC, material NUMERIC, transporte NUMERIC,
  costo_directo NUMERIC, costo_indirecto NUMERIC, costo_total NUMERIC, precio NUMERIC,
  capitulo INT, item TEXT, cantidad NUMERIC, precio_total NUMERIC,
  peso NUMERIC, avance JSONB, con_partida BOOLEAN, peso_partida NUMERIC, avance_partida JSONB,
  codigo_rubro TEXT
) ON COMMIT DROP;
INSERT INTO semilla_apu VALUES
{valores(filas_apu)};

INSERT INTO apu (public_id, presupuesto_id, codigo, descripcion, unidad, porcentaje_indirecto,
  porcentaje_herramienta_menor, costo_directo, costo_indirecto, costo_total, precio_unitario)
SELECT pg_temp.semilla_id(6, v.n), p.id, v.codigo, v.descripcion, v.unidad, v.ci, v.hm,
  v.costo_directo, v.costo_indirecto, v.costo_total, v.precio
FROM semilla_apu v
JOIN presupuesto p ON p.public_id = pg_temp.semilla_id(4, v.version)
ORDER BY v.n;

INSERT INTO apu_seccion (apu_id, tipo, subtotal, orden)
SELECT a.id, s.tipo, s.subtotal, s.orden
FROM semilla_apu v
JOIN apu a ON a.public_id = pg_temp.semilla_id(6, v.n)
CROSS JOIN LATERAL (VALUES ('EQUIPO', v.equipo, {primera}), ('MANO_OBRA', v.mano_obra, {primera + 1}),
  ('MATERIAL', v.material, {primera + 2}), ('TRANSPORTE', v.transporte, {primera + 3})) s(tipo, subtotal, orden)
ORDER BY v.n, s.orden;

INSERT INTO rubro (public_id, capitulo_id, apu_id, item, codigo, descripcion, unidad, cantidad,
  precio_unitario, precio_total)
SELECT pg_temp.semilla_id(8, v.n), c.id, a.id, v.item, COALESCE(v.codigo_rubro, v.codigo), v.descripcion,
  v.unidad, v.cantidad, v.precio, v.precio_total
FROM semilla_apu v
JOIN apu a ON a.public_id = pg_temp.semilla_id(6, v.n)
JOIN capitulo c ON c.public_id = pg_temp.semilla_id(5, v.capitulo)
ORDER BY v.n;

INSERT INTO actividad (public_id, cronograma_id, rubro_id, peso_ponderado, avance_por_periodo,
  peso_partida, avance_partida)
SELECT pg_temp.semilla_id(10, v.n), c.id, r.id, v.peso, v.avance,
  CASE WHEN v.con_partida THEN COALESCE(v.peso_partida, v.peso) END,
  CASE WHEN v.con_partida THEN COALESCE(v.avance_partida, v.avance) END
FROM semilla_apu v
JOIN rubro r ON r.public_id = pg_temp.semilla_id(8, v.n)
JOIN cronograma c ON c.public_id = pg_temp.semilla_id(9, v.version)
ORDER BY v.n;

-- La unidad es la del insumo, y la descripción también si va vacía. Sin insumo = herramienta menor.
-- «propio» es el precio escrito en la fila, si no usa el del insumo.
INSERT INTO apu_detalle (public_id, seccion_id, insumo_id, descripcion, orden, es_herramienta_menor,
  cantidad, costo_hora, rendimiento, unidad, costo, tarifa_jornal, precio_unitario_tarifa)
SELECT pg_temp.semilla_id(7, v.n), s.id, i.id, COALESCE(v.descripcion, i.descripcion), v.orden, v.insumo IS NULL,
  v.cantidad, v.costo_hora, v.rendimiento, i.unidad, v.costo,
  CASE WHEN v.seccion <= 2 THEN v.propio::numeric END,
  CASE WHEN v.seccion > 2 THEN v.propio::numeric END
FROM (VALUES
{valores(filas_detalle)}
) v(n, apu, seccion, orden, insumo, cantidad, costo_hora, rendimiento, costo, descripcion, propio)
JOIN apu a ON a.public_id = pg_temp.semilla_id(6, v.apu)
JOIN apu_seccion s ON s.apu_id = a.id AND s.orden = v.seccion + {primera - 1}
LEFT JOIN insumo i ON i.codigo = v.insumo
  AND i.base_id = (SELECT id FROM base_insumos WHERE public_id = pg_temp.semilla_id(2, 1))
ORDER BY v.n;

-- La siguiente semilla de la misma transacción vuelve a crearlas.
DROP TABLE semilla_presupuesto, semilla_capitulo, semilla_apu;
RAISE NOTICE '%: cargado', {lit(args.codigo)};
END $semilla$;""")
