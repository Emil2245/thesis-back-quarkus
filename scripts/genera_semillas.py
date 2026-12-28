#!/usr/bin/env python3
"""Genera semillas/ a partir de los datos de semillas/datos/ (planes 055, 060 y 062).

    python3 scripts/genera_semillas.py generar              # escribe catalogo/ y ejemplos/
    python3 scripts/genera_semillas.py generar --comprobar  # no escribe; falla si algún archivo no está al día

    python3 scripts/genera_semillas.py extraer 02-lico-upec-2026-004 LICO-UPEC-2026-004 \\
        --psql "docker exec -i mi-postgres psql -U propuestas -d propuestas"

«generar» solo lee archivos y da siempre los mismos bytes. «extraer» saca a CSV un proyecto ya cargado y verificado
en una base local; hace falta si cambian el motor o una tabla. Solo lee la base (transacción READ ONLY) y copia los
importes tal como están guardados. Los dos se detienen si algo no cumple lo que la salida da por supuesto.
"""

import argparse
import csv
import hashlib
import io
import json
import re
import shlex
import subprocess
import sys
import unicodedata
from decimal import Decimal
from pathlib import Path

SEMILLAS = Path(__file__).resolve().parent.parent / "semillas"
DATOS = SEMILLAS / "datos"
SECCIONES = ["EQUIPO", "MANO_OBRA", "MATERIAL", "TRANSPORTE"]
PARAMETROS = """porcentaje_herramienta_menor porcentaje_indirecto iva moneda mostrar_secciones_vacias
    sufijos_seccion_activos mostrar_subtotales_seccion mostrar_subtotales_pie mostrar_nombre_proyecto_header
    enumerar_apus mensaje_footer modo_codigo_rubro ci_individual_habilitado redondeo_costo_hora
    redondeo_costo_fila redondeo_subtotales redondeo_costo_directo redondeo_costo_indirecto
    redondeo_precio_unitario redondeo_renglon redondeo_empates""".split()
PROYECTO = """nombre_proyecto codigo descripcion anio fecha_inicio plazo_ejecucion plazo_unidad
    direccion_institucional subdireccion_institucional titulo_et_1 titulo_et_2""".split()

# Columnas de cada CSV. Una celda vacía es NULL. En «insumos», «capitulos» y «apus», n es el número con el que se
# nombra la fila y del que sale su identificador: el de un insumo publicado no se cambia ni se reutiliza.
TABLAS = {
    "proyecto": [*PROYECTO, "primera_seccion"],
    "parametros": PARAMETROS,
    "presupuestos": "version vigente origen notas ci total unidad_tiempo periodos total_revisado huella".split(),
    "insumos": "n codigo tipo descripcion unidad precio".split(),
    "capitulos": "n version padre item descripcion orden total".split(),
    "apus": """n version codigo descripcion unidad ci hm equipo mano_obra material transporte costo_directo
        costo_indirecto costo_total precio capitulo item cantidad precio_total peso avance con_partida peso_partida
        avance_partida codigo_rubro""".split(),
    "filas": "apu seccion orden insumo cantidad costo_hora rendimiento costo descripcion propio".split(),
}
TEXTO = set(
    """nombre_proyecto codigo descripcion fecha_inicio plazo_unidad direccion_institucional subdireccion_institucional
    titulo_et_1 titulo_et_2 moneda mensaje_footer modo_codigo_rubro redondeo_empates notas unidad_tiempo huella tipo
    unidad item avance avance_partida codigo_rubro insumo""".split()
)
BOOLEANO = set(
    """mostrar_secciones_vacias sufijos_seccion_activos mostrar_subtotales_seccion mostrar_subtotales_pie
    mostrar_nombre_proyecto_header enumerar_apus ci_individual_habilitado vigente con_partida""".split()
)
ENTERO = set("n version origen padre orden periodos capitulo apu seccion anio plazo_ejecucion primera_seccion".split())
CON_SALTOS = {"notas", "mensaje_footer"}
OPCIONAL = {
    "proyecto": "descripcion fecha_inicio subdireccion_institucional titulo_et_1 titulo_et_2".split(),
    "parametros": """mensaje_footer redondeo_costo_hora redondeo_costo_fila redondeo_subtotales redondeo_costo_directo
        redondeo_costo_indirecto redondeo_renglon""".split(),
    "presupuestos": "origen notas ci total_revisado huella".split(),
    "insumos": [],
    "capitulos": ["padre"],
    "apus": "ci hm peso_partida avance_partida codigo_rubro".split(),
    "filas": "insumo cantidad costo_hora rendimiento descripcion propio".split(),
}
# Números de insumos que ya no están en insumos.csv. Solo hace falta si se retiró alguno.
RETIRADOS = ["n", "codigo"]
CORRECCIONES = "tabla clave campo valor_actual valor_correcto fuente".split()
# Dónde está una fila, para decirlo si algo falla. No es una columna de los datos.
EN = object()


def exigir(condicion, mensaje):
    if not condicion:
        sys.exit(f"No se pueden generar las semillas: {mensaje}")


def exigir_texto(v, donde):
    """Lo que no puede llevar ningún texto: iría a la base sin que nadie lo viera, o partiría el SQL."""
    exigir(v == v.strip(), f"{donde}: «{v}» empieza o termina con espacios")
    exigir(unicodedata.is_normalized("NFC", v), f"{donde}: «{v}» lleva una tilde como carácter aparte; escríbalo en NFC")
    exigir("$semilla$" not in v and "$catalogo$" not in v, f"{donde}: «{v}» contiene la marca que delimita el SQL")


# --- extraer: de la base a CSV ---------------------------------------------------------------------


def celda(v):
    """El valor como texto; los números, sin ceros de más."""
    if v is None:
        return ""
    if isinstance(v, bool):
        return "TRUE" if v else "FALSE"
    if isinstance(v, Decimal):
        s = format(v, "f")
        return s.rstrip("0").rstrip(".") if "." in s else s
    if isinstance(v, dict):
        return json.dumps(dict(sorted(v.items(), key=lambda p: int(p[0]))), separators=(",", ":"))
    exigir(v != "" and "\r" not in str(v), "hay un texto vacío o con retorno de carro, que el CSV no distinguiría")
    return str(v)


def escribir_csv(carpeta, tabla, filas):
    salida = io.StringIO()
    escritor = csv.writer(salida, lineterminator="\n")
    escritor.writerow(RETIRADOS if tabla == "retirados" else TABLAS[tabla])
    escritor.writerows([celda(v) for v in fila] for fila in filas)
    (carpeta / f"{tabla}.csv").write_text(salida.getvalue(), encoding="utf-8", newline="")


def numerar_insumos(codigos, anteriores, retirados):
    """El número de cada código, y los retirados. Un número publicado no cambia de insumo ni se reutiliza."""
    conocidos = {**retirados, **anteriores}
    siguiente = max(conocidos.values(), default=0) + 1
    numeros = {}
    for codigo in codigos:
        if codigo not in conocidos:
            conocidos[codigo] = siguiente
            siguiente += 1
        numeros[codigo] = conocidos[codigo]
    return numeros, {c: n for c, n in conocidos.items() if c not in numeros}


def numerar(filas):
    return {f["id"]: n for n, f in enumerate(filas, 1)}


def extraer(args):
    def leer(sql):
        """Filas como diccionarios; los números quedan en Decimal con los decimales guardados."""
        r = subprocess.run(
            [*shlex.split(args.psql), "-qAtX", "-v", "ON_ERROR_STOP=1", "-v", f"codigo={args.codigo}",
             "-v", f"cuenta={args.cuenta}"],
            input=f"BEGIN READ ONLY;\nSELECT row_to_json(t) FROM ({sql}) t;\nCOMMIT;\n",
            capture_output=True,
            text=True,
        )  # fmt: skip
        exigir(r.returncode == 0, r.stderr)
        return [json.loads(linea, parse_float=Decimal) for linea in r.stdout.splitlines()]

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
    for d in detalles:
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
            n_apu[s["apu_id"]], SECCIONES.index(s["tipo"]) + 1, d["orden"], i and i["codigo"], d["cantidad"], d["costo_hora"],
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
    carpeta = DATOS / args.carpeta
    anteriores, retirados = (
        {x["codigo"]: int(x["n"]) for x in leer_csv(carpeta / f"{tabla}.csv", columnas)} if (carpeta / f"{tabla}.csv").exists() else {}
        for tabla, columnas in (("insumos", TABLAS["insumos"]), ("retirados", RETIRADOS))
    )
    numeros, retirados = numerar_insumos([i["codigo"] for i in insumos], anteriores, retirados)
    filas_insumo = sorted(
        [numeros[i["codigo"]], i["codigo"], i["tipo"], i["descripcion"], i["unidad"], i["precio_unitario"]] for i in insumos
    )

    carpeta.mkdir(parents=True, exist_ok=True)
    escribir_csv(carpeta, "proyecto", [[*(proyecto[c] for c in PROYECTO), primera]])
    escribir_csv(carpeta, "parametros", [[parametros[c] for c in PARAMETROS]])
    escribir_csv(carpeta, "presupuestos", filas_presupuesto)
    escribir_csv(carpeta, "insumos", filas_insumo)
    if retirados:
        escribir_csv(carpeta, "retirados", sorted([n, c] for c, n in retirados.items()))
    escribir_csv(carpeta, "capitulos", filas_capitulo)
    escribir_csv(carpeta, "apus", filas_apu)
    escribir_csv(carpeta, "filas", filas_detalle)


# --- generar: de los datos a SQL -------------------------------------------------------------------


def lit(columna, v):
    """Literal SQL de una celda."""
    if v == "":
        return "NULL"
    if columna in TEXTO:
        return "'" + v.replace("'", "''") + "'"
    exigir(re.fullmatch(r"-?\d+(\.\d+)?|TRUE|FALSE", v), f"«{v}» no es un valor de la columna {columna}")
    return v


def valores(tabla, filas, numeradas=False):
    return ",\n".join(
        "(" + ",".join([str(n)] * numeradas + [lit(c, f[c]) for c in TABLAS[tabla]]) + ")"
        for n, f in enumerate(filas, 1)
    )


def leer_csv(ruta, columnas, opcionales=()):
    """Las filas de un CSV, con cada celda comprobada por separado."""
    nombre = f"{ruta.parent.name}/{ruta.name}"
    filas, inicio = [], 2
    try:
        with ruta.open(encoding="utf-8", newline="") as archivo:
            lector = csv.DictReader(archivo, strict=True)
            exigir(lector.fieldnames == columnas, f"{nombre}: las columnas son {lector.fieldnames} y deben ser {columnas}")
            for f in lector:
                donde = f"{nombre}, fila {inicio}"
                inicio = lector.line_num + 1
                exigir(
                    None not in f and None not in f.values(),
                    f"{donde}: tiene celdas de más o de menos; quizá una coma sin comillas o una comilla sin cerrar",
                )
                for c, v in f.items():
                    exigir_celda(c, v, c in opcionales, f"{donde}, columna {c}")
                f[EN] = donde
                filas.append(f)
    except csv.Error as e:
        exigir(False, f"{nombre}, desde la fila {inicio}: el CSV no se puede leer; quizá una comilla sin cerrar ({e})")
    except UnicodeDecodeError:
        exigir(False, f"{nombre}: no está en UTF-8")
    return filas


def exigir_celda(columna, v, opcional, donde):
    if v == "":
        exigir(opcional, f"{donde}: está vacía")
    elif columna in TEXTO or columna in CORRECCIONES:
        exigir_texto(v, donde)
        exigir(columna in CON_SALTOS or not re.search(r"[\r\n]", v), f"{donde}: hay un salto de línea; quizá una comilla sin cerrar")
    elif columna in BOOLEANO:
        exigir(v in ("TRUE", "FALSE"), f"{donde}: «{v}» no es TRUE ni FALSE")
    elif columna in ENTERO:
        exigir(re.fullmatch(r"\d+", v), f"{donde}: «{v}» no es un número entero")
    else:
        exigir(re.fullmatch(r"-?\d+(\.\d+)?", v), f"{donde}: «{v}» no es un número; los decimales van con punto")


def unicas(filas, *columnas):
    """Las filas por el valor de esas columnas, que no se puede repetir."""
    vistas = {}
    for f in filas:
        clave = tuple(f[c] for c in columnas)
        exigir(clave not in vistas, f"{f[EN]}: repite {', '.join(columnas)} {', '.join(clave)}, que ya está en {vistas.get(clave, f)[EN]}")
        vistas[clave] = f
    return {c[0] if len(columnas) == 1 else c: f for c, f in vistas.items()}


def exigir_insumo(i):
    exigir(i["tipo"] in SECCIONES, f"{i[EN]}: el tipo «{i['tipo']}» no es {', '.join(SECCIONES)}")
    exigir(len(i["codigo"]) <= 50, f"{i[EN]}: el código pasa de 50 caracteres")
    exigir(len(i["unidad"]) <= 10, f"{i[EN]}: la unidad «{i['unidad']}» pasa de 10 caracteres")
    exigir(i["tipo"] in SECCIONES[2:] or i["unidad"] == "h", f"{i[EN]}: la unidad de {i['tipo']} es h, no «{i['unidad']}»")
    precio = Decimal(i["precio"])
    exigir(precio > 0, f"{i[EN]}: el precio {i['precio']} no es mayor que 0")
    exigir(precio == round(precio, 6), f"{i[EN]}: el precio {i['precio']} tiene más de 6 decimales")


def leer_fuente(f):
    """Los datos de un documento, comprobados."""
    carpeta = DATOS / f["carpeta"]
    d = {tabla: leer_csv(carpeta / f"{tabla}.csv", columnas, OPCIONAL[tabla]) for tabla, columnas in TABLAS.items()}
    for tabla in ("proyecto", "parametros"):
        exigir(len(d[tabla]) == 1, f"{carpeta.name}/{tabla}.csv: debe tener una sola fila")

    insumos = unicas(d["insumos"], "codigo")
    numeros = {int(n) for n in unicas(d["insumos"], "n")}
    ruta = carpeta / "retirados.csv"
    retirados = leer_csv(ruta, RETIRADOS) if ruta.exists() else []
    for x in retirados:
        exigir(int(x["n"]) not in numeros and x["codigo"] not in insumos, f"{x[EN]}: ese número o ese código sigue en insumos.csv")
    numeros |= {int(n) for n in unicas(retirados, "n")}
    huecos = sorted(set(range(1, max(numeros) + 1)) - numeros)
    exigir(not huecos, f"{carpeta.name}/insumos.csv: faltan los números {huecos}; si se retiró un insumo, anótelo en retirados.csv")
    for i in d["insumos"]:
        exigir_insumo(i)

    versiones = unicas(d["presupuestos"], "version")
    for p in d["presupuestos"]:
        exigir(p["origen"] in {"", *versiones}, f"{p[EN]}: no existe la versión de origen {p['origen']}")
    capitulos = unicas(d["capitulos"], "n")
    for c in d["capitulos"]:
        exigir(c["version"] in versiones, f"{c[EN]}: no existe la versión {c['version']}")
        exigir(
            c["padre"] == "" or capitulos.get(c["padre"], {}).get("version") == c["version"],
            f"{c[EN]}: no existe el capítulo padre {c['padre']} en la versión {c['version']}",
        )
    apus = unicas(d["apus"], "n")
    unicas(d["apus"], "version", "codigo")
    for a in d["apus"]:
        exigir(a["version"] in versiones, f"{a[EN]}: no existe la versión {a['version']}")
        exigir(
            capitulos.get(a["capitulo"], {}).get("version") == a["version"],
            f"{a[EN]}: no existe el capítulo {a['capitulo']} en la versión {a['version']}",
        )

    unicas(d["filas"], "apu", "seccion", "orden")
    for x in d["filas"]:
        exigir(x["apu"] in apus, f"{x[EN]}: no existe el APU {x['apu']}")
        exigir(x["seccion"] in ("1", "2", "3", "4"), f"{x[EN]}: la sección {x['seccion']} no es 1, 2, 3 ni 4")
        if x["insumo"] == "":
            exigir(x["propio"] == "", f"{x[EN]}: la herramienta menor no lleva precio; si es un insumo, falta su código")
            exigir(x["descripcion"] != "", f"{x[EN]}: la herramienta menor no tiene descripción")
            continue
        exigir(x["insumo"] in insumos, f"{x[EN]}: no existe el insumo {x['insumo']}")
        i = insumos[x["insumo"]]
        exigir(i["tipo"] == SECCIONES[int(x["seccion"]) - 1], f"{x[EN]}: el insumo {i['codigo']} es {i['tipo']} y está en otra sección")
        exigir(x["cantidad"] != "", f"{x[EN]}: falta la cantidad")
        exigir(x["propio"] == "" or Decimal(x["propio"]) > 0, f"{x[EN]}: el precio {x['propio']} no es mayor que 0")
        exigir(x["propio"] == "" or Decimal(x["propio"]) != Decimal(i["precio"]), f"{x[EN]}: fija el mismo precio que ya tiene el insumo")
    usados = {x["insumo"] for x in d["filas"]}
    for i in d["insumos"]:
        exigir(i["codigo"] in usados, f"{i[EN]}: ninguna fila usa el insumo {i['codigo']}")
    con_filas = {x["apu"] for x in d["filas"]}
    for a in d["apus"]:
        exigir(a["n"] in con_filas, f"{a[EN]}: el APU {a['codigo']} no tiene filas")
    for codigo in f["fuera_de_la_base"]:
        exigir(codigo in insumos, f"fuentes.json, {f['proceso']}: se excluye el insumo {codigo}, que no existe")
    return d


def leer_correcciones(datos):
    """Correcciones de escritura de las bases centrales y de la biblioteca, nunca de los ejemplos."""
    ruta = DATOS / "ortografia.csv"
    correcciones = leer_csv(ruta, CORRECCIONES) if ruta.exists() else []
    unicas(correcciones, "tabla", "clave", "campo")
    for c in correcciones:
        exigir(c["tabla"] in ("insumo", "apu"), f"{c[EN]}: la tabla «{c['tabla']}» no es insumo ni apu")
        exigir(c["campo"] in ("descripcion", "unidad"), f"{c[EN]}: no se corrige «{c['campo']}»")
        proceso, _, codigo = c["clave"].partition(": ")
        exigir(proceso in datos, f"{c[EN]}: no existe el proceso «{proceso}»; la clave es «proceso: código»")
        f, d = datos[proceso]
        filas = [x for x in d[c["tabla"] + "s"] if x["codigo"] == codigo]
        exigir(filas, f"{c[EN]}: {proceso} no tiene el {c['tabla']} «{codigo}»")
        exigir(c["tabla"] == "apu" or codigo not in f["fuera_de_la_base"], f"{c[EN]}: el insumo {codigo} no está en la base central")
        exigir(
            all(x[c["campo"]] == c["valor_actual"] for x in filas),
            f"{c[EN]}: el valor actual es «{filas[0][c['campo']]}», no «{c['valor_actual']}»",
        )
        exigir(c["valor_correcto"] != c["valor_actual"], f"{c[EN]}: no corrige nada")
    return correcciones


def insumos_centrales(f, d, correcciones):
    """Los del ejemplo, sin los excluidos y con la escritura corregida, si hay correcciones."""
    insumos = [dict(i) for i in d["insumos"] if i["codigo"] not in f["fuera_de_la_base"]]
    por_clave = {f"{f['proceso']}: {i['codigo']}": i for i in insumos}
    for c in correcciones:
        if c["tabla"] == "insumo" and c["clave"] in por_clave:
            por_clave[c["clave"]][c["campo"]] = c["valor_correcto"]
            exigir_insumo(por_clave[c["clave"]])
    return insumos


def normal(texto):
    """Sin tildes, mayúsculas ni espacios de más; la eñe cuenta. Como IdentidadInsumo en Core."""
    sin_tildes = re.sub(r"(?<![nN])[\u0300-\u036f]", "", unicodedata.normalize("NFD", texto))
    return " ".join(sin_tildes.split()).lower()


def biblioteca(f, d, centrales, correcciones):
    """Una plantilla por cada APU distinto de la versión vigente, con los insumos de su base central."""
    corregido = {}
    for c in correcciones:
        proceso, _, _ = c["clave"].partition(": ")
        if c["tabla"] == "apu" and proceso == f["proceso"]:
            # Por el texto, no por el código: un APU repetido lleva la misma corrección.
            corregido[c["campo"], c["valor_actual"]] = c["valor_correcto"]
    central = {i["codigo"]: i for i in centrales}
    filas = {}
    for x in d["filas"]:
        filas.setdefault(x["apu"], []).append(x)
    vigente = next(p["version"] for p in d["presupuestos"] if p["vigente"] == "TRUE")
    fuera, plantillas = dict(f["fuera_de_la_biblioteca"]), {}
    for a in d["apus"]:
        if a["version"] != vigente:
            continue
        nombre = corregido.get(("descripcion", a["descripcion"]), a["descripcion"])
        unidad = corregido.get(("unidad", a["unidad"]), a["unidad"])
        exigir(len(unidad) <= 10, f"{a[EN]}: la unidad «{unidad}» pasa de 10 caracteres")
        propias = filas[a["n"]]
        composicion = sorted((x["insumo"], *(Decimal(x[c] or 0) for c in ("cantidad", "rendimiento"))) for x in propias)
        clave = (normal(nombre), normal(unidad), a["hm"], tuple(composicion))
        if clave in plantillas:
            exigir(a["codigo"] not in fuera, f"fuentes.json, {f['proceso']}: el APU {a['codigo']} ya no entra; repite otro")
            continue
        plantillas[clave] = None  # También el que se excluye, para que no entre un repetido suyo.
        if fuera.pop(a["codigo"], None) is None:
            plantillas[clave] = plantilla(f, a, nombre, unidad, propias, central)
    exigir(not fuera, f"fuentes.json, {f['proceso']}: se excluyen los APU {', '.join(fuera)}, que no existen")
    return [p for p in plantillas.values() if p]


def plantilla(f, a, nombre, unidad, filas, central):
    arreglo = f["herramienta_menor_en_la_biblioteca"].get(a["codigo"])
    hm = arreglo["porcentaje"] if arreglo else a["hm"]
    exigir(
        not arreglo or any(x["insumo"] == arreglo["insumo"] for x in filas),
        f"fuentes.json, {f['proceso']}: el APU {a['codigo']} no usa {arreglo and arreglo['insumo']}",
    )
    # Al 0 %, el APU original no la tenía.
    con_hm = any(x["insumo"] == "" for x in filas) and (hm == "" or Decimal(hm) != 0)
    lineas = {s: [] for s in SECCIONES}
    for x in filas:
        seccion = lineas[SECCIONES[int(x["seccion"]) - 1]]
        if x["insumo"] == "":
            if con_hm:
                seccion.append({"esHerramientaMenor": True, **({"porcentajeHerramientaMenor": hm} if hm else {})})
            continue
        if arreglo and x["insumo"] == arreglo["insumo"]:
            continue
        exigir(x["insumo"] in central, f"{x[EN]}: la biblioteca usa el insumo {x['insumo']}, que no está en la base central")
        exigir(x["propio"] == "", f"{x[EN]}: la fila fija su precio y una plantilla no lleva precios")
        i = central[x["insumo"]]
        seccion.append({
            "insumoCentralId": id_central(f, 2, int(i["n"])).strip("'"),
            "insumoCodigo": i["codigo"], "insumoDescripcion": i["descripcion"], "insumoUnidad": i["unidad"],
            "cantidad": x["cantidad"], **({"rendimiento": x["rendimiento"]} if x["rendimiento"] else {}),
        })  # fmt: skip
    return {
        "id": id_plantilla(f, a["codigo"]),
        "nombre": nombre,
        "unidad": unidad,
        "contenido": {
            **({} if con_hm else {"sinHerramientaMenor": True}),
            "origen": {"proyecto": f["proyecto"], "proceso": f["proceso"], "apu": a["codigo"]},
            "secciones": [{"tipo": s, "lineas": lineas[s]} for s in SECCIONES],
        },
    }


def id_plantilla(f, codigo):
    """Identificador fijo: el documento y un resumen del código del APU, que no depende del orden de los datos."""
    return f"0192f6c4-7c8a-7abc-82{f['numero']:02d}-{hashlib.sha256(codigo.encode()).hexdigest()[:12]}"


def sql_base_central(f, insumos):
    return f"""\
-- Base central: {f["base"]} (plan 060).
-- Generado por scripts/genera_semillas.py; no editar a mano. Lo carga scripts/cargar-catalogo.sh.
-- La fecha de cada precio es la de publicación del proceso, {f["publicado"]}. Si la base ya está o un administrador
-- la borró, no se toca nada: desde la primera carga la mantiene él.

DO $catalogo$
DECLARE
  _nombre CONSTANT TEXT := {lit("descripcion", f["base"])};
  _base BIGINT;
BEGIN
-- Hace esperar a otra carga simultánea, que después encuentra la base y no la repite.
PERFORM pg_advisory_xact_lock(hashtext('semillas/catalogo'));

IF EXISTS (SELECT 1 FROM base_insumos WHERE public_id = {id_central(f, 1, 1)}) THEN
  RAISE NOTICE 'Base central «%»: ya estaba; no se toca', _nombre;
  RETURN;
ELSIF {borrado("admin.base_editada", id_central(f, 1, 1))} THEN
  RAISE NOTICE 'Base central «%»: un administrador la borró; no se repone', _nombre;
  RETURN;
END IF;

INSERT INTO base_insumos (public_id, nombre, tipo) VALUES ({id_central(f, 1, 1)}, _nombre, 'CENTRAL')
RETURNING id INTO _base;

INSERT INTO insumo (public_id, base_id, codigo, tipo, descripcion, unidad, precio_unitario, updated_at)
SELECT {id_central(f, 2, "v.n")}, _base, v.codigo, v.tipo, v.descripcion, v.unidad, v.precio, {fecha(f)}
FROM (VALUES
{valores("insumos", insumos)}
) v(n, codigo, tipo, descripcion, unidad, precio)
ORDER BY v.n;

RAISE NOTICE 'Base central «%»: {len(insumos)} insumos cargados', _nombre;
END $catalogo$;
"""


def id_central(f, tabla, n):
    """Identificadores fijos: documento, tabla (1 base, 2 insumo) y número. Otra serie que la de los ejemplos."""
    prefijo = f"0192f6c4-7c8a-7abc-81{f['numero']:02d}-{tabla:02d}"
    return f"'{prefijo}{n:010d}'" if isinstance(n, int) else f"('{prefijo}' || lpad({n}::text, 10, '0'))::uuid"


def fecha(f):
    """Mediodía en Ecuador: el mismo día en cualquier zona horaria."""
    return f"timestamptz '{f['publicado']} 12:00-05'"


def borrado(evento, public_id):
    """Si consta en la bitácora que un administrador lo borró."""
    return (
        f"EXISTS (SELECT 1 FROM log_actividad WHERE evento = '{evento}'\n"
        f"    AND entidad_public_id = {public_id} AND detalle->>'operacion' = 'borrar')"
    )


def sql_plantillas(plantillas):
    filas = ",\n".join(
        f"('{p['id']}'::uuid,{lit('descripcion', p['nombre'])},{lit('unidad', p['unidad'])},"
        + lit("descripcion", json.dumps(p["contenido"], ensure_ascii=False, separators=(",", ":")))
        + "::jsonb)"
        for p in plantillas
    )
    return f"""\
-- Biblioteca de APU: las plantillas del sistema, sacadas de los documentos publicados (plan 062).
-- Generado por scripts/genera_semillas.py; no editar a mano. Lo carga scripts/cargar-catalogo.sh.
-- No llevan precios: cada línea nombra su insumo central, y el precio sale de la base del proyecto o de esa
-- central. Una plantilla que ya está o que un administrador borró no se toca.

DO $catalogo$
DECLARE
  _nuevas INT;
BEGIN
PERFORM pg_advisory_xact_lock(hashtext('semillas/catalogo'));

INSERT INTO plantilla_apu (public_id, nombre, tipo, unidad, snapshot_secciones)
SELECT v.public_id, v.nombre, 'SISTEMA', v.unidad, v.secciones
FROM (VALUES
{filas}
) v(public_id, nombre, unidad, secciones)
WHERE NOT EXISTS (SELECT 1 FROM plantilla_apu p WHERE p.public_id = v.public_id)
  AND NOT {borrado("admin.plantilla_editada", "v.public_id")}
ORDER BY v.public_id;

GET DIAGNOSTICS _nuevas = ROW_COUNT;
RAISE NOTICE 'Plantillas de APU: % cargadas de {len(plantillas)}', _nuevas;
END $catalogo$;
"""


def sql_ejemplo(f, d):
    p = d["proyecto"][0]
    codigo = lit("codigo", p["codigo"])
    primera = int(p["primera_seccion"])
    return f"""\
-- Semilla {f["numero"]}: proyecto de ejemplo {p["codigo"]} (planes 055 y 060).
-- Generado por scripts/genera_semillas.py; no editar a mano. Lo carga scripts/cargar-ejemplos.sh.
-- Datos publicados en el portal de compras públicas, sin personas ni oferentes. Los importes son los que
-- calculó y guardó el sistema. La cuenta dueña llega en el parámetro de sesión ejemplos.cuenta. Cada insumo
-- queda enlazado con el suyo de la base central, que carga scripts/cargar-catalogo.sh y hace falta antes.

DO $semilla$
DECLARE
  _correo TEXT := current_setting('ejemplos.cuenta');
  _cuenta usuario%ROWTYPE;
  _ajenos TEXT;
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
$$ SELECT ('0192f6c4-7c8a-7abc-8{f["numero"]:03d}-' || lpad(tabla::text, 2, '0') || lpad(n::text, 10, '0'))::uuid $$;

IF EXISTS (SELECT 1 FROM proyecto WHERE public_id = pg_temp.semilla_id(1, 1)
    OR (usuario_id = _cuenta.id AND codigo = {codigo})) THEN
  RAISE NOTICE '%: ya estaba; no se toca', {codigo};
  RETURN;
ELSIF NOT EXISTS (SELECT 1 FROM base_insumos WHERE public_id = {id_central(f, 1, 1)})
    AND NOT {borrado("admin.base_editada", id_central(f, 1, 1))} THEN
  RAISE EXCEPTION '%: falta su base central. Ejecute antes scripts/cargar-catalogo.sh', {codigo};
END IF;

INSERT INTO proyecto (public_id, usuario_id, estado, disponible_para_copiar, {", ".join(PROYECTO)})
SELECT pg_temp.semilla_id(1, 1), _cuenta.id, 'FINALIZADO', TRUE,
  {", ".join(lit(c, p[c]) + ("::date" if c == "fecha_inicio" else "") for c in PROYECTO)};

INSERT INTO parametros_proyecto (proyecto_id, {", ".join(PARAMETROS)})
SELECT id, {", ".join(lit(c, d["parametros"][0][c]) for c in PARAMETROS)}
FROM proyecto WHERE public_id = pg_temp.semilla_id(1, 1);

INSERT INTO base_insumos (public_id, nombre, tipo, proyecto_id)
SELECT pg_temp.semilla_id(2, 1), 'Insumos del proyecto #' || id, 'PROYECTO', id
FROM proyecto WHERE public_id = pg_temp.semilla_id(1, 1);

INSERT INTO insumo (public_id, base_id, codigo, tipo, descripcion, unidad, precio_unitario, updated_at,
  insumo_central_id)
SELECT pg_temp.semilla_id(3, v.n), b.id, v.codigo, v.tipo, v.descripcion, v.unidad, v.precio, {fecha(f)},
  (SELECT c.id FROM insumo c WHERE c.public_id = {id_central(f, 2, "v.n")})
FROM (VALUES
{valores("insumos", d["insumos"])}
) v(n, codigo, tipo, descripcion, unidad, precio)
JOIN base_insumos b ON b.public_id = pg_temp.semilla_id(2, 1)
ORDER BY v.n;

-- Un número publicado no cambia de insumo: si no, el enlace uniría dos distintos sin que se notara.
SELECT string_agg(i.codigo || ' con ' || c.codigo, ', ' ORDER BY i.id) INTO _ajenos
FROM insumo i
JOIN insumo c ON c.id = i.insumo_central_id AND c.codigo <> i.codigo
WHERE i.base_id = (SELECT id FROM base_insumos WHERE public_id = pg_temp.semilla_id(2, 1));
IF _ajenos IS NOT NULL THEN
  RAISE EXCEPTION '%: los números de insumo no son los de su base central; enlazaría %', {codigo}, _ajenos;
END IF;

CREATE TEMP TABLE semilla_presupuesto (
  version INT, vigente BOOLEAN, origen INT, notas TEXT, ci NUMERIC, total NUMERIC,
  unidad_tiempo TEXT, periodos INT, total_revisado NUMERIC, huella TEXT
) ON COMMIT DROP;
INSERT INTO semilla_presupuesto VALUES
{valores("presupuestos", d["presupuestos"])};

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
{valores("capitulos", d["capitulos"])};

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
{valores("apus", d["apus"])};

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
{valores("filas", d["filas"], numeradas=True)}
) v(n, apu, seccion, orden, insumo, cantidad, costo_hora, rendimiento, costo, descripcion, propio)
JOIN apu a ON a.public_id = pg_temp.semilla_id(6, v.apu)
JOIN apu_seccion s ON s.apu_id = a.id AND s.orden = v.seccion + {primera - 1}
LEFT JOIN insumo i ON i.codigo = v.insumo
  AND i.base_id = (SELECT id FROM base_insumos WHERE public_id = pg_temp.semilla_id(2, 1))
ORDER BY v.n;

-- La siguiente semilla de la misma transacción vuelve a crearlas.
DROP TABLE semilla_presupuesto, semilla_capitulo, semilla_apu;
RAISE NOTICE '%: cargado', {codigo};
END $semilla$;
"""


def generar(args):
    fuentes = json.loads((DATOS / "fuentes.json").read_text(encoding="utf-8"))
    for campo in ("numero", "carpeta", "proceso"):
        exigir(len({f[campo] for f in fuentes}) == len(fuentes), f"fuentes.json: hay un valor repetido en {campo}")
    datos = {f["proceso"]: (f, leer_fuente(f)) for f in fuentes}
    correcciones = leer_correcciones(datos)
    salida, plantillas = {}, []
    for f, d in datos.values():
        propios = insumos_centrales(f, d, correcciones)
        plantillas += biblioteca(f, d, propios, correcciones)
        salida[f"catalogo/{f['carpeta']}.sql"] = sql_base_central(f, propios)
        salida[f"ejemplos/{f['carpeta']}.sql"] = sql_ejemplo(f, d)
    exigir(len({p["id"] for p in plantillas}) == len(plantillas), "dos plantillas tienen el mismo identificador")
    salida["catalogo/04-plantillas-apu.sql"] = sql_plantillas(plantillas)

    distintos = [r for r, sql in salida.items() if not (SEMILLAS / r).exists() or (SEMILLAS / r).read_bytes() != sql.encode()]
    if args.comprobar:
        exigir(not distintos, "no están al día: " + ", ".join(distintos))
    for r in [] if args.comprobar else distintos:
        (SEMILLAS / r).parent.mkdir(exist_ok=True)
        (SEMILLAS / r).write_bytes(salida[r].encode())
    print(f"{len(salida)} archivos, " + ("al día" if args.comprobar else f"{len(distintos)} cambiados"))


def main():
    a = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ordenes = a.add_subparsers(dest="orden", required=True)
    g = ordenes.add_parser("generar", help="escribe los SQL a partir de semillas/datos/")
    g.add_argument("--comprobar", action="store_true", help="solo dice si los SQL están al día")
    g.set_defaults(ejecutar=generar)
    e = ordenes.add_parser("extraer", help="saca a CSV un proyecto de una base local")
    e.add_argument("carpeta", help="carpeta de semillas/datos/ que se escribe")
    e.add_argument("codigo", help="código del proyecto en la base")
    e.add_argument("--psql", required=True, help="orden de psql con su conexión")
    e.add_argument("--cuenta", default="", help="correo del dueño, si varios proyectos tienen ese código")
    e.add_argument("--sin-firmantes", action="store_true", help="omite los firmantes; sin esto se detiene si hay")
    e.set_defaults(ejecutar=extraer)
    args = a.parse_args()
    args.ejecutar(args)


if __name__ == "__main__":
    main()
