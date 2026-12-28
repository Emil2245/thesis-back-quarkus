-- Semilla 2: proyecto de ejemplo LICO-UPEC-2026-004 (planes 055 y 060).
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
$$ SELECT ('0192f6c4-7c8a-7abc-8002-' || lpad(tabla::text, 2, '0') || lpad(n::text, 10, '0'))::uuid $$;

IF EXISTS (SELECT 1 FROM proyecto WHERE public_id = pg_temp.semilla_id(1, 1)
    OR (usuario_id = _cuenta.id AND codigo = 'LICO-UPEC-2026-004')) THEN
  RAISE NOTICE '%: ya estaba; no se toca', 'LICO-UPEC-2026-004';
  RETURN;
ELSIF NOT EXISTS (SELECT 1 FROM base_insumos WHERE public_id = '0192f6c4-7c8a-7abc-8102-010000000001')
    AND NOT EXISTS (SELECT 1 FROM log_actividad WHERE evento = 'admin.base_editada'
    AND entidad_public_id = '0192f6c4-7c8a-7abc-8102-010000000001' AND detalle->>'operacion' = 'borrar') THEN
  RAISE EXCEPTION '%: falta su base central. Ejecute antes scripts/cargar-catalogo.sh', 'LICO-UPEC-2026-004';
END IF;

INSERT INTO proyecto (public_id, usuario_id, estado, disponible_para_copiar, nombre_proyecto, codigo, descripcion, anio, fecha_inicio, plazo_ejecucion, plazo_unidad, direccion_institucional, subdireccion_institucional, titulo_et_1, titulo_et_2)
SELECT pg_temp.semilla_id(1, 1), _cuenta.id, 'FINALIZADO', TRUE,
  'Impermeabilización de cubiertas del campus principal de la UPEC', 'LICO-UPEC-2026-004', 'Licitación de obras. Universidad Politécnica Estatal del Carchi (UPEC), Tulcán. Datos publicados en el portal de compras públicas.', 2026, NULL::date, 4, 'MES', 'Universidad Politécnica Estatal del Carchi (UPEC)', NULL, NULL, NULL;

INSERT INTO parametros_proyecto (proyecto_id, porcentaje_herramienta_menor, porcentaje_indirecto, iva, moneda, mostrar_secciones_vacias, sufijos_seccion_activos, mostrar_subtotales_seccion, mostrar_subtotales_pie, mostrar_nombre_proyecto_header, enumerar_apus, mensaje_footer, modo_codigo_rubro, ci_individual_habilitado, redondeo_costo_hora, redondeo_costo_fila, redondeo_subtotales, redondeo_costo_directo, redondeo_costo_indirecto, redondeo_precio_unitario, redondeo_renglon, redondeo_empates)
SELECT id, 0.05, 0.2, 0.15, 'USD', TRUE, TRUE, TRUE, FALSE, FALSE, FALSE, 'Este precio no incluye IVA', 'AUTOGENERADO', TRUE, NULL, 2, NULL, NULL, NULL, 5, 2, 'HALF_UP'
FROM proyecto WHERE public_id = pg_temp.semilla_id(1, 1);

INSERT INTO base_insumos (public_id, nombre, tipo, proyecto_id)
SELECT pg_temp.semilla_id(2, 1), 'Insumos del proyecto #' || id, 'PROYECTO', id
FROM proyecto WHERE public_id = pg_temp.semilla_id(1, 1);

INSERT INTO insumo (public_id, base_id, codigo, tipo, descripcion, unidad, precio_unitario, updated_at,
  insumo_central_id)
SELECT pg_temp.semilla_id(3, v.n), b.id, v.codigo, v.tipo, v.descripcion, v.unidad, v.precio, timestamptz '2026-10-20 12:00-05',
  (SELECT c.id FROM insumo c WHERE c.public_id = ('0192f6c4-7c8a-7abc-8102-02' || lpad(v.n::text, 10, '0'))::uuid)
FROM (VALUES
(1,'EQ-0001','EQUIPO','Martillo neumatico','h',4.85),
(2,'MO-0001','MANO_OBRA','Peon en general (Estr. Oc. E2)','h',4.34),
(3,'MO-0002','MANO_OBRA','Ayudante (Estr.Oc E2)','h',4.34),
(4,'MO-0003','MANO_OBRA','MAESTRO MAYOR','h',4.87),
(5,'EQ-0002','EQUIPO','HIDROLAVADORA','h',3.53),
(6,'EQ-0003','EQUIPO','Amoladora','h',1.55),
(7,'MAT-0001','MATERIAL','Disco de copa con cerda metálica 4''''','u',5.5),
(8,'MO-0004','MANO_OBRA','ALBAÑIL','h',4.39),
(9,'MAT-0002','MATERIAL','Mortero autonivelante','kg',0.15),
(10,'MAT-0003','MATERIAL','AGUA','m3',0.32),
(11,'EQ-0004','EQUIPO','AMOLADORA','h',1.45),
(12,'MO-0005','MANO_OBRA','Hojalatero (Estr. Oc. D2)','h',4.39),
(13,'EQ-0005','EQUIPO','HERRAMIENTA MENOR (5% M.O.)','h',0.2),
(14,'EQ-0006','EQUIPO','CONCRETERA','h',6),
(15,'MAT-0004','MATERIAL','ESTUCO PARA EXTERIOR','saco',22),
(16,'MAT-0005','MATERIAL','Resina vinil acrílica','kg',5.9),
(17,'MO-0006','MANO_OBRA','PEON E2','h',4.34),
(18,'MO-0007','MANO_OBRA','INSTALADOR DE REVESTIMIENTO EN GENERAL D2','h',4.39),
(19,'MAT-0006','MATERIAL','Agua','m3',0.22),
(20,'MAT-0007','MATERIAL','IMPERMEABILIZANTE ELASTOMÉRICO PARA LOSAS','L',7.05),
(21,'MAT-0008','MATERIAL','MALLA IMPERMEABILIZANTE; ANCHO MÍNIMO=1.50 M','m2',1.11),
(22,'MAT-0009','MATERIAL','Rejilla de aluminio tipo cúpula 110mm','u',24.73),
(23,'MAT-0010','MATERIAL','Lámina de tool','m',2.8),
(24,'MAT-0011','MATERIAL','Taco fisher con tornillo','u',0.25),
(25,'EQ-0007','EQUIPO','SOPLETE A GAS','h',1.28),
(26,'MAT-0012','MATERIAL','Lamina impermeable asfaltica (Inc. imprimante y material de pagado)','m2',17.25)
) v(n, codigo, tipo, descripcion, unidad, precio)
JOIN base_insumos b ON b.public_id = pg_temp.semilla_id(2, 1)
ORDER BY v.n;

-- Un número publicado no cambia de insumo: si no, el enlace uniría dos distintos sin que se notara.
SELECT string_agg(i.codigo || ' con ' || c.codigo, ', ' ORDER BY i.id) INTO _ajenos
FROM insumo i
JOIN insumo c ON c.id = i.insumo_central_id AND c.codigo <> i.codigo
WHERE i.base_id = (SELECT id FROM base_insumos WHERE public_id = pg_temp.semilla_id(2, 1));
IF _ajenos IS NOT NULL THEN
  RAISE EXCEPTION '%: los números de insumo no son los de su base central; enlazaría %', 'LICO-UPEC-2026-004', _ajenos;
END IF;

CREATE TEMP TABLE semilla_presupuesto (
  version INT, vigente BOOLEAN, origen INT, notas TEXT, ci NUMERIC, total NUMERIC,
  unidad_tiempo TEXT, periodos INT, total_revisado NUMERIC, huella TEXT
) ON COMMIT DROP;
INSERT INTO semilla_presupuesto VALUES
(1,TRUE,NULL,NULL,NULL,603591.86,'MES',4,603591.86,'f0d21eb2024b86f14cfec394261bd1884d2d706e6417c1f9a15ee1967254acb5'),
(2,FALSE,1,'Oferta adjudicada',NULL,567376.32,'MES',4,567376.32,'26034d67cb6b5b700c6d23b272a744a6d95d5eacadc6850abab6a1bd052a27d5');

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
(1,1,NULL,'1','Impermeabilización de cubiertas del campus principal de la UPEC',1,603591.86),
(2,2,NULL,'1','Impermeabilización de cubiertas del campus principal de la UPEC',1,567376.32);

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
(1,1,'1','Picado y retiro de masillado existente','m2',NULL,NULL,1.6,2.75,0,0,4.35,0.87,5.22,5.22,1,'1.1',213.785,1115.96,0.18488652,'{"1":"0.09244407","2":"0.09244245"}',FALSE,NULL,NULL,NULL),
(2,1,'2','Picado y retiro de gres','m2',NULL,NULL,2.12,3.67,0,0,5.79,1.158,6.948,6.948,1,'1.2',167.64,1164.76,0.19297146,'{"1":"0.19297146"}',FALSE,NULL,NULL,NULL),
(3,1,'3','Limpieza de cubiertas','m2',NULL,NULL,0.86,2.02,0.55,0,3.43,0.686,4.116,4.116,1,'1.3',16494.42,67891.03,11.24783724,'{"1":"3.74890408","2":"3.74890411","3":"3.75002905"}',FALSE,NULL,NULL,NULL),
(4,1,'4','Masillado de pisos e=5cm','m2',NULL,NULL,0.09,1.85,15,0,16.94,3.388,20.328,20.328,1,'1.4',213.785,4345.82,0.71999314,'{"2":"0.35999657","3":"0.35999657"}',FALSE,NULL,NULL,NULL),
(5,1,'5','Picado de pared e=3cm','m',NULL,NULL,0.46,2.12,0,0,2.58,0.516,3.096,3.096,1,'1.5',3668.8,11358.6,1.88183452,'{"1":"0.94091726","2":"0.94091726"}',FALSE,NULL,NULL,NULL),
(6,1,'6','Remoción de estuco exterior deteriorado','m2',NULL,NULL,0.09,1.85,0,0,1.94,0.388,2.328,2.328,1,'1.6',5282.24,12297.05,2.0373121,'{"1":"1.01865603","2":"1.01865607"}',FALSE,NULL,NULL,NULL),
(7,1,'7','Estuco exterior','m2',NULL,0,2.48,5.45,1.83,0,9.76,1.952,11.712,11.712,1,'1.7',5282.24,61865.59,10.24957328,'{"2":"3.41618256","3":"3.41618259","4":"3.41720813"}',FALSE,NULL,NULL,NULL),
(8,1,'8','Impermeabilizante elastomérico','m2',NULL,NULL,2.53,8.13,8.22,0,18.88,3.776,22.656,22.656,1,'1.8',5282.24,119674.43,19.82704505,'{"2":"6.60835451","3":"6.60835452","4":"6.61033602"}',FALSE,NULL,NULL,NULL),
(9,1,'9','Rejilla tipo cúpula 110 mm','u',NULL,NULL,0.25,5.07,24.73,0,30.05,6.01,36.06,36.06,1,'1.9',186,6707.16,1.11120783,'{"4":"1.11120783"}',FALSE,NULL,NULL,NULL),
(10,1,'10','Provisión e Instalación de perfil de tool (corta gotas)','m',NULL,NULL,0.05,0.92,3.61,0,4.58,0.916,5.496,5.496,1,'1.10',2342.186,12872.65,2.13267455,'{"2":"0.71082136","3":"0.71081973","4":"0.71103346"}',FALSE,NULL,NULL,NULL),
(11,1,'11','Provisión e Instalación de lámina asfáltica','m2',NULL,NULL,0.69,3.69,18.11,0,22.49,4.498,26.988,26.988,1,'1.11',11275.3377,304298.81,50.41466431,'{"2":"16.80320869","3":"16.80320706","4":"16.80824856"}',FALSE,NULL,NULL,NULL),
(12,2,'1','Picado y retiro de masillado existente','m2',0.128,NULL,1.6,2.75,0,0,4.35,0.5568,4.9068,4.9068,2,'1.1',213.785,1049,0.18488611,'{"1":"0.09244387","2":"0.09244224"}',FALSE,NULL,NULL,NULL),
(13,2,'2','Picado y retiro de gres','m2',0.128,NULL,2.12,3.67,0,0,5.79,0.74112,6.53112,6.53112,2,'1.2',167.63773,1094.86,0.19296893,'{"1":"0.19296893"}',FALSE,NULL,NULL,NULL),
(14,2,'3','Limpieza de cubiertas','m2',0.128,NULL,0.86,2.02,0.55,0,3.43,0.43904,3.86904,3.86904,2,'1.3',16494.418523,63817.57,11.24783812,'{"1":"3.74890438","2":"3.74890439","3":"3.75002935"}',FALSE,NULL,NULL,NULL),
(15,2,'4','Masillado de pisos e=5cm','m2',0.128,NULL,0.09,1.85,15,0,16.94,2.16832,19.10832,19.10832,2,'1.4',213.785,4085.07,0.71999304,'{"2":"0.35999650","3":"0.35999654"}',FALSE,NULL,NULL,NULL),
(16,2,'5','Picado de pared e=3cm','m',0.128,NULL,0.46,2.12,0,0,2.58,0.33024,2.91024,2.91024,2,'1.5',3668.797,10677.08,1.88183391,'{"1":"0.94091694","2":"0.94091697"}',FALSE,NULL,NULL,NULL),
(17,2,'6','Remoción de estuco exterior deteriorado','m2',0.128,NULL,0.09,1.85,0,0,1.94,0.24832,2.18832,2.18832,2,'1.6',5282.24,11559.23,2.03731273,'{"1":"1.01865717","2":"1.01865556"}',FALSE,NULL,NULL,NULL),
(18,2,'7','Estuco exterior','m2',0.128,0,2.48,5.45,1.83,0,9.76,1.24928,11.00928,11.00928,2,'1.7',5282.24,58153.66,10.24957474,'{"2":"3.41618305","3":"3.41618307","4":"3.41720862"}',FALSE,NULL,NULL,NULL),
(19,2,'8','Impermeabilizante elastomérico','m2',0.128,NULL,2.53,8.13,8.22,0,18.88,2.41664,21.29664,21.29664,2,'1.8',5282.24,112493.96,19.8270453,'{"2":"6.60835459","3":"6.60835461","4":"6.61033610"}',FALSE,NULL,NULL,NULL),
(20,2,'9','Rejilla tipo cúpula 110 mm','u',0.128,NULL,0.25,5.07,24.73,0,30.05,3.8464,33.8964,33.8964,2,'1.9',186,6304.73,1.11120781,'{"4":"1.11120781"}',FALSE,NULL,NULL,NULL),
(21,2,'10','Provisión e Instalación de perfil de tool (corta gotas)','m',0.127998,NULL,0.05,0.92,3.61,0,4.58,0.586231,5.166231,5.16623,2,'1.10',2342.186,12100.27,2.13267096,'{"2":"0.71082016","3":"0.71081853","4":"0.71103227"}',FALSE,NULL,NULL,NULL),
(22,2,'11','Provisión e Instalación de lámina asfáltica','m2',0.128,NULL,0.69,3.69,18.11,0,22.49,2.87872,25.36872,25.36872,2,'1.11',11275.3377,286040.89,50.41466835,'{"2":"16.80321004","3":"16.80320840","4":"16.80824991"}',FALSE,NULL,NULL,NULL);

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
CROSS JOIN LATERAL (VALUES ('EQUIPO', v.equipo, 1), ('MANO_OBRA', v.mano_obra, 2),
  ('MATERIAL', v.material, 3), ('TRANSPORTE', v.transporte, 4)) s(tipo, subtotal, orden)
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
(1,1,1,1,NULL,NULL,0,NULL,0.14,'Herramienta Menor 5%MO',NULL),
(2,1,1,2,'EQ-0001',1,4.85,0.3,1.46,NULL,NULL),
(3,1,2,1,'MO-0001',1,4.34,0.3,1.3,NULL,NULL),
(4,1,2,2,'MO-0002',1,4.34,0.3,1.3,NULL,NULL),
(5,1,2,3,'MO-0003',0.1,0.487,0.3,0.15,NULL,NULL),
(6,2,1,1,NULL,NULL,0,NULL,0.18,'Herramienta Menor 5%MO',NULL),
(7,2,1,2,'EQ-0001',1,4.85,0.4,1.94,NULL,NULL),
(8,2,2,1,'MO-0001',1,4.34,0.4,1.74,NULL,NULL),
(9,2,2,2,'MO-0003',0.1,0.487,0.4,0.19,NULL,NULL),
(10,2,2,3,'MO-0002',1,4.34,0.4,1.74,NULL,NULL),
(11,3,1,1,NULL,NULL,0,NULL,0.1,'Herramienta Menor 5%MO',NULL),
(12,3,1,2,'EQ-0002',1,3.53,0.15,0.53,NULL,NULL),
(13,3,1,3,'EQ-0003',1,1.55,0.15,0.23,NULL,NULL),
(14,3,2,1,'MO-0001',1,4.34,0.15,0.65,NULL,NULL),
(15,3,2,2,'MO-0003',0.1,0.487,0.15,0.07,NULL,NULL),
(16,3,2,3,'MO-0002',2,8.68,0.15,1.3,NULL,NULL),
(17,3,3,1,'MAT-0001',0.1,0,NULL,0.55,NULL,NULL),
(18,4,1,1,NULL,NULL,0,NULL,0.09,'Herramienta Menor 5%MO',NULL),
(19,4,2,1,'MO-0001',1,4.34,0.2,0.87,NULL,NULL),
(20,4,2,2,'MO-0004',1,4.39,0.2,0.88,NULL,NULL),
(21,4,2,3,'MO-0003',0.1,0.487,0.2,0.1,NULL,NULL),
(22,4,3,1,'MAT-0002',100,0,NULL,15,NULL,NULL),
(23,4,3,2,'MAT-0003',0.01,0,NULL,0,NULL,NULL),
(24,5,1,1,NULL,NULL,0,NULL,0.11,'Herramienta Menor 5%MO',NULL),
(25,5,1,2,'EQ-0004',1,1.45,0.243,0.35,NULL,NULL),
(26,5,2,1,'MO-0001',1,4.34,0.243,1.05,NULL,NULL),
(27,5,2,2,'MO-0004',1,4.39,0.243,1.07,NULL,NULL),
(28,6,1,1,NULL,NULL,0,NULL,0.09,'Herramienta Menor 5%MO',NULL),
(29,6,2,1,'MO-0001',1,4.34,0.2,0.87,NULL,NULL),
(30,6,2,2,'MO-0005',1,4.39,0.2,0.88,NULL,NULL),
(31,6,2,3,'MO-0003',0.1,0.487,0.2,0.1,NULL,NULL),
(32,7,1,1,NULL,NULL,0,NULL,0,'Herramienta Menor 0%MO',NULL),
(33,7,1,2,'EQ-0005',1,0.2,0.4,0.08,NULL,NULL),
(34,7,1,3,'EQ-0006',1,6,0.4,2.4,NULL,NULL),
(35,7,2,1,'MO-0002',1,4.34,0.4,1.74,NULL,NULL),
(36,7,2,2,'MO-0004',1,4.39,0.4,1.76,NULL,NULL),
(37,7,2,3,'MO-0003',1,4.87,0.4,1.95,NULL,NULL),
(38,7,3,1,'MAT-0004',0.08,0,NULL,1.76,NULL,NULL),
(39,7,3,2,'MAT-0003',0.02,0,NULL,0.01,NULL,NULL),
(40,7,3,3,'MAT-0005',0.01,0,NULL,0.06,NULL,NULL),
(41,8,1,1,NULL,NULL,0,NULL,0.41,'Herramienta Menor 5%MO',NULL),
(42,8,1,2,'EQ-0002',1,3.53,0.6,2.12,NULL,NULL),
(43,8,2,1,'MO-0006',2,8.68,0.6,5.21,NULL,NULL),
(44,8,2,2,'MO-0003',0.1,0.487,0.6,0.29,NULL,NULL),
(45,8,2,3,'MO-0007',1,4.39,0.6,2.63,NULL,NULL),
(46,8,3,1,'MAT-0006',0.01,0,NULL,0,NULL,NULL),
(47,8,3,2,'MAT-0007',1,0,NULL,7.05,NULL,NULL),
(48,8,3,3,'MAT-0008',1.05,0,NULL,1.17,NULL,NULL),
(49,9,1,1,NULL,NULL,0,NULL,0.25,'Herramienta Menor 5%MO',NULL),
(50,9,2,1,'MO-0001',1,4.34,0.55,2.39,NULL,NULL),
(51,9,2,2,'MO-0005',1,4.39,0.55,2.41,NULL,NULL),
(52,9,2,3,'MO-0003',0.1,0.487,0.55,0.27,NULL,NULL),
(53,9,3,1,'MAT-0009',1,0,NULL,24.73,NULL,NULL),
(54,10,1,1,NULL,NULL,0,NULL,0.05,'Herramienta Menor 5%MO',NULL),
(55,10,2,1,'MO-0005',1,4.39,0.1,0.44,NULL,NULL),
(56,10,2,2,'MO-0003',0.1,0.487,0.1,0.05,NULL,NULL),
(57,10,2,3,'MO-0001',1,4.34,0.1,0.43,NULL,NULL),
(58,10,3,1,'MAT-0010',1.02,0,NULL,2.86,NULL,NULL),
(59,10,3,2,'MAT-0011',3,0,NULL,0.75,NULL,NULL),
(60,11,1,1,NULL,NULL,0,NULL,0.18,'Herramienta Menor 5%MO',NULL),
(61,11,1,2,'EQ-0007',1,1.28,0.4,0.51,NULL,NULL),
(62,11,2,1,'MO-0001',1,4.34,0.4,1.74,NULL,NULL),
(63,11,2,2,'MO-0005',1,4.39,0.4,1.76,NULL,NULL),
(64,11,2,3,'MO-0003',0.1,0.487,0.4,0.19,NULL,NULL),
(65,11,3,1,'MAT-0012',1.05,0,NULL,18.11,NULL,NULL),
(66,12,1,1,NULL,NULL,0,NULL,0.14,'Herramienta Menor 5%MO',NULL),
(67,12,1,2,'EQ-0001',1,4.85,0.3,1.46,NULL,NULL),
(68,12,2,1,'MO-0001',1,4.34,0.3,1.3,NULL,NULL),
(69,12,2,2,'MO-0002',1,4.34,0.3,1.3,NULL,NULL),
(70,12,2,3,'MO-0003',0.1,0.487,0.3,0.15,NULL,NULL),
(71,13,1,1,NULL,NULL,0,NULL,0.18,'Herramienta Menor 5%MO',NULL),
(72,13,1,2,'EQ-0001',1,4.85,0.4,1.94,NULL,NULL),
(73,13,2,1,'MO-0001',1,4.34,0.4,1.74,NULL,NULL),
(74,13,2,2,'MO-0003',0.1,0.487,0.4,0.19,NULL,NULL),
(75,13,2,3,'MO-0002',1,4.34,0.4,1.74,NULL,NULL),
(76,14,1,1,NULL,NULL,0,NULL,0.1,'Herramienta Menor 5%MO',NULL),
(77,14,1,2,'EQ-0002',1,3.53,0.15,0.53,NULL,NULL),
(78,14,1,3,'EQ-0003',1,1.55,0.15,0.23,NULL,NULL),
(79,14,2,1,'MO-0001',1,4.34,0.15,0.65,NULL,NULL),
(80,14,2,2,'MO-0003',0.1,0.487,0.15,0.07,NULL,NULL),
(81,14,2,3,'MO-0002',2,8.68,0.15,1.3,NULL,NULL),
(82,14,3,1,'MAT-0001',0.1,0,NULL,0.55,NULL,NULL),
(83,15,1,1,NULL,NULL,0,NULL,0.09,'Herramienta Menor 5%MO',NULL),
(84,15,2,1,'MO-0001',1,4.34,0.2,0.87,NULL,NULL),
(85,15,2,2,'MO-0004',1,4.39,0.2,0.88,NULL,NULL),
(86,15,2,3,'MO-0003',0.1,0.487,0.2,0.1,NULL,NULL),
(87,15,3,1,'MAT-0002',100,0,NULL,15,NULL,NULL),
(88,15,3,2,'MAT-0003',0.01,0,NULL,0,NULL,NULL),
(89,16,1,1,NULL,NULL,0,NULL,0.11,'Herramienta Menor 5%MO',NULL),
(90,16,1,2,'EQ-0004',1,1.45,0.243,0.35,NULL,NULL),
(91,16,2,1,'MO-0001',1,4.34,0.243,1.05,NULL,NULL),
(92,16,2,2,'MO-0004',1,4.39,0.243,1.07,NULL,NULL),
(93,17,1,1,NULL,NULL,0,NULL,0.09,'Herramienta Menor 5%MO',NULL),
(94,17,2,1,'MO-0001',1,4.34,0.2,0.87,NULL,NULL),
(95,17,2,2,'MO-0005',1,4.39,0.2,0.88,NULL,NULL),
(96,17,2,3,'MO-0003',0.1,0.487,0.2,0.1,NULL,NULL),
(97,18,1,1,NULL,NULL,0,NULL,0,'Herramienta Menor 0%MO',NULL),
(98,18,1,2,'EQ-0005',1,0.2,0.4,0.08,NULL,NULL),
(99,18,1,3,'EQ-0006',1,6,0.4,2.4,NULL,NULL),
(100,18,2,1,'MO-0002',1,4.34,0.4,1.74,NULL,NULL),
(101,18,2,2,'MO-0004',1,4.39,0.4,1.76,NULL,NULL),
(102,18,2,3,'MO-0003',1,4.87,0.4,1.95,NULL,NULL),
(103,18,3,1,'MAT-0004',0.08,0,NULL,1.76,NULL,NULL),
(104,18,3,2,'MAT-0003',0.02,0,NULL,0.01,NULL,NULL),
(105,18,3,3,'MAT-0005',0.01,0,NULL,0.06,NULL,NULL),
(106,19,1,1,NULL,NULL,0,NULL,0.41,'Herramienta Menor 5%MO',NULL),
(107,19,1,2,'EQ-0002',1,3.53,0.6,2.12,NULL,NULL),
(108,19,2,1,'MO-0006',2,8.68,0.6,5.21,NULL,NULL),
(109,19,2,2,'MO-0003',0.1,0.487,0.6,0.29,NULL,NULL),
(110,19,2,3,'MO-0007',1,4.39,0.6,2.63,NULL,NULL),
(111,19,3,1,'MAT-0006',0.01,0,NULL,0,NULL,NULL),
(112,19,3,2,'MAT-0007',1,0,NULL,7.05,NULL,NULL),
(113,19,3,3,'MAT-0008',1.05,0,NULL,1.17,NULL,NULL),
(114,20,1,1,NULL,NULL,0,NULL,0.25,'Herramienta Menor 5%MO',NULL),
(115,20,2,1,'MO-0001',1,4.34,0.55,2.39,NULL,NULL),
(116,20,2,2,'MO-0005',1,4.39,0.55,2.41,NULL,NULL),
(117,20,2,3,'MO-0003',0.1,0.487,0.55,0.27,NULL,NULL),
(118,20,3,1,'MAT-0009',1,0,NULL,24.73,NULL,NULL),
(119,21,1,1,NULL,NULL,0,NULL,0.05,'Herramienta Menor 5%MO',NULL),
(120,21,2,1,'MO-0005',1,4.39,0.1,0.44,NULL,NULL),
(121,21,2,2,'MO-0003',0.1,0.487,0.1,0.05,NULL,NULL),
(122,21,2,3,'MO-0001',1,4.34,0.1,0.43,NULL,NULL),
(123,21,3,1,'MAT-0010',1.02,0,NULL,2.86,NULL,NULL),
(124,21,3,2,'MAT-0011',3,0,NULL,0.75,NULL,NULL),
(125,22,1,1,NULL,NULL,0,NULL,0.18,'Herramienta Menor 5%MO',NULL),
(126,22,1,2,'EQ-0007',1,1.28,0.4,0.51,NULL,NULL),
(127,22,2,1,'MO-0001',1,4.34,0.4,1.74,NULL,NULL),
(128,22,2,2,'MO-0005',1,4.39,0.4,1.76,NULL,NULL),
(129,22,2,3,'MO-0003',0.1,0.487,0.4,0.19,NULL,NULL),
(130,22,3,1,'MAT-0012',1.05,0,NULL,18.11,NULL,NULL)
) v(n, apu, seccion, orden, insumo, cantidad, costo_hora, rendimiento, costo, descripcion, propio)
JOIN apu a ON a.public_id = pg_temp.semilla_id(6, v.apu)
JOIN apu_seccion s ON s.apu_id = a.id AND s.orden = v.seccion + 0
LEFT JOIN insumo i ON i.codigo = v.insumo
  AND i.base_id = (SELECT id FROM base_insumos WHERE public_id = pg_temp.semilla_id(2, 1))
ORDER BY v.n;

-- La siguiente semilla de la misma transacción vuelve a crearlas.
DROP TABLE semilla_presupuesto, semilla_capitulo, semilla_apu;
RAISE NOTICE '%: cargado', 'LICO-UPEC-2026-004';
END $semilla$;
