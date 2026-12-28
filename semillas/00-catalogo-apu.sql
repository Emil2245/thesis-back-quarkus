-- Semilla 0: base central de 93 insumos y 12 plantillas de APU del sistema (plan 059). Lo carga
-- scripts/cargar-ejemplos.sh; no son de ninguna cuenta. Las plantillas no llevan precios: cada línea nombra un
-- insumo por su código y el precio sale de la base del proyecto o de esta. Va antes que los proyectos porque la
-- base central más antigua es la primera en la que se busca.
-- Es un punto de partida: si ya hay algo de este catálogo, un administrador pudo cambiarlo y no se toca nada.

DO $catalogo$
DECLARE
  _base BIGINT;
BEGIN
-- Hace esperar a otra carga simultánea, que después encuentra el catálogo y no lo repite.
PERFORM pg_advisory_xact_lock(hashtext('semillas/00-catalogo'));

IF EXISTS (SELECT 1 FROM base_insumos WHERE public_id = '0192f6c4-7c8a-7abc-8000-000000000001')
    OR EXISTS (SELECT 1 FROM plantilla_apu WHERE public_id IN (
      '0192f6c4-7c8a-7abc-8000-000000002001',
      '0192f6c4-7c8a-7abc-8000-000000002010',
      '0192f6c4-7c8a-7abc-8000-000000002011',
      '0192f6c4-7c8a-7abc-8000-000000002012',
      '0192f6c4-7c8a-7abc-8000-000000002013',
      '0192f6c4-7c8a-7abc-8000-000000002014',
      '0192f6c4-7c8a-7abc-8000-000000002015',
      '0192f6c4-7c8a-7abc-8000-000000002016',
      '0192f6c4-7c8a-7abc-8000-000000002017',
      '0192f6c4-7c8a-7abc-8000-000000002018',
      '0192f6c4-7c8a-7abc-8000-000000002019',
      '0192f6c4-7c8a-7abc-8000-000000002020')) THEN
  RAISE NOTICE 'Catálogo: ya estaba; no se toca';
  RETURN;
END IF;

INSERT INTO base_insumos (public_id, nombre, tipo) VALUES
  ('0192f6c4-7c8a-7abc-8000-000000000001', 'Base IESS Cetro Médico Tulcán', 'CENTRAL')
RETURNING id INTO _base;

INSERT INTO insumo (base_id, public_id, codigo, tipo, descripcion, unidad, precio_unitario) VALUES
  (_base, '0192f6c4-7c8a-7abc-8000-000000005001', 'MO-001', 'MANO_OBRA', 'Maestro mayor en ejecución de  obras civiles  (EO C1)', 'h', 4.75),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005002', 'MO-002', 'MANO_OBRA', 'Peón (EO E2)', 'h', 4.23),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005003', 'EQ-001', 'EQUIPO', 'Volqueta', 'h', 25.0),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005004', 'EQ-002', 'EQUIPO', 'Cargadora frontal', 'h', 29.65),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005005', 'MO-003', 'MANO_OBRA', 'Chofer: Volquetas ( EO C1) (CHOFERES PROFESIONALES)', 'h', 6.22),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005006', 'MO-004', 'MANO_OBRA', 'Operador cargadora frontal (Payloader sobre ruedas u orugas) (OPER-EO C1 GRUPO I)', 'h', 4.75),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005007', 'EQ-003', 'EQUIPO', 'Andamio', 'h', 0.1),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005008', 'EQ-004', 'EQUIPO', 'Cortadora eléctrica de porcelanato/cerámica', 'h', 0.75),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005009', 'EQ-005', 'EQUIPO', 'Amoladora', 'h', 1.17),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005010', 'MO-005', 'MANO_OBRA', 'Instalador de revestimiento en general  (EO D2)', 'h', 4.28),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005011', 'MA-001', 'MATERIAL', 'Mortero adhesivo bicomponente', 'Kg', 0.59),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005012', 'MA-002', 'MATERIAL', 'Emporador', 'Kg', 1.12),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005013', 'MA-003', 'MATERIAL', 'Agua', 'm3', 0.9),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005014', 'MA-004', 'MATERIAL', 'Porcelanato rectificado en pared (0.60x 0.30 m)', 'm2', 16.32),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005015', 'EQ-006', 'EQUIPO', 'Taladro eléctrico', 'h', 1.1),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005016', 'MO-006', 'MANO_OBRA', 'Carpintero  (EO D2)', 'h', 4.28),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005017', 'MA-005', 'MATERIAL', 'Jaladera de acero inoxidable para puerta corrediza de tablero de densidad media', 'u', 7.61),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005018', 'MA-006', 'MATERIAL', 'Tacos y tornillos', 'u', 0.05),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005019', 'MA-007', 'MATERIAL', 'Kit de accesorios para puerta corrediza tipo granero incluye rieles y rodillo,conectores de riel y pared,tapas', 'u', 97.0),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005020', 'MA-008', 'MATERIAL', 'Tablero de fibra de densidad media 10mm', 'm2', 21.89),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005021', 'MA-009', 'MATERIAL', 'Hoja de puertas en tablero de fibra de densidad media RH tamborada', 'm2', 88.54),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005022', 'EQ-007', 'EQUIPO', 'Sierra circular', 'h', 1.5),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005023', 'MO-007', 'MANO_OBRA', 'Ayudante de carpintero (EO E2)', 'h', 4.23),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005024', 'MA-010', 'MATERIAL', 'Pegamento blanco para madera', 'gal', 10.55),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005025', 'MA-011', 'MATERIAL', 'Tablero de fibra de densidad media- RH 15mm melamínico', 'm2', 22.02),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005026', 'MA-012', 'MATERIAL', 'Riel de deslizamiento en cajones', 'm', 3.71),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005027', 'MA-013', 'MATERIAL', 'Tablero contrachapado 15mm industrial', 'm2', 14.09),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005028', 'MA-014', 'MATERIAL', 'Sellador para superficie', 'gal', 32.5),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005029', 'MA-015', 'MATERIAL', 'Tornillos de madera y cubre huecos', 'u', 0.1),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005030', 'MA-016', 'MATERIAL', 'Niveladores de altura para mueble', 'u', 1.27),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005031', 'MA-017', 'MATERIAL', 'Bisagra de cazoleta', 'u', 1.34),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005032', 'EQ-008', 'EQUIPO', 'Soldadora oxiacetilénica', 'h', 2.0),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005033', 'MA-018', 'MATERIAL', 'Electrodos TIG (10 unidades 1.6x175mm)', 'Kg', 16.5),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005034', 'MA-019', 'MATERIAL', 'Tubo de acero inoxidable 2"x1.5mm', 'm', 8.22),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005035', 'MA-020', 'MATERIAL', 'Sujecciones de acero inoxidable pasamanos muro', 'u', 10.2),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005036', 'MO-008', 'MANO_OBRA', 'Electricista (EO D2)', 'h', 4.28),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005037', 'MO-009', 'MANO_OBRA', 'Ayudante de electricista (EO E2)', 'h', 4.23),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005038', 'MO-010', 'MANO_OBRA', 'Maestro Eléctrico/liniero/subestaciónes ( EO C1)', 'h', 4.75),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005039', 'MA-021', 'MATERIAL', 'Centro de Tomas para Quirófano (4 tomas dúplex  y 4 tomas tierra)', 'u', 406.0),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005040', 'MA-022', 'MATERIAL', 'Cinta aislante', 'u', 0.97),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005041', 'MA-023', 'MATERIAL', 'Centro de carga trifásico de 12 espacios', 'u', 109.73),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005042', 'EQ-009', 'EQUIPO', 'Escalera tipo tijera', 'h', 0.1),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005043', 'MA-024', 'MATERIAL', 'Cable flexible THHN Flex # 12 AWG', 'm', 0.57),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005044', 'MA-025', 'MATERIAL', 'Amarras de 10 cm plásticas', 'u', 0.02),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005045', 'MA-026', 'MATERIAL', 'Patch cord cat 6A F/UTP 3ft', 'u', 14.15),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005046', 'MA-027', 'MATERIAL', 'Etiqueta de identificación', 'u', 0.42),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005047', 'MA-028', 'MATERIAL', 'Expansores de 3/8"', 'u', 0.6),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005048', 'MA-029', 'MATERIAL', 'Tuercas 3/8"', 'u', 0.05),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005049', 'MA-030', 'MATERIAL', 'Arandelas 3/8"', 'u', 0.05),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005050', 'MA-031', 'MATERIAL', 'Varilla roscada galvanizada 3/8"', 'm', 1.69),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005051', 'MA-032', 'MATERIAL', 'Sujetador de bandeja 1/4 lamina galvanizada', 'u', 0.15),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005052', 'MA-033', 'MATERIAL', 'Canal estructural troquelado 1 5/8"de ancho x 1 5/8" de alto', 'm', 4.93),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005053', 'EQ-010', 'EQUIPO', 'Martillo neumático rompedor', 'h', 6.8),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005054', 'EQ-011', 'EQUIPO', 'Cortadora de hormigón', 'h', 1.28),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005055', 'MO-011', 'MANO_OBRA', 'Operador de equipo liviano (EO D2)', 'h', 4.28),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005056', 'MA-034', 'MATERIAL', 'Aditivo ligante con base a látex', 'Kg', 6.75),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005057', 'MA-035', 'MATERIAL', 'Cemento portland', 'Kg', 0.16),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005058', 'MA-036', 'MATERIAL', 'Arena puesta en obra', 'm3', 12.5),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005059', 'MO-012', 'MANO_OBRA', 'Plomero  (EO D2)', 'h', 4.28),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005060', 'MO-013', 'MANO_OBRA', 'Ayudante de plomero (EO E2)', 'h', 4.23),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005061', 'MA-037', 'MATERIAL', 'Válvula de compuerta de bronce 3/4" o 19mm', 'u', 20.21),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005062', 'MA-038', 'MATERIAL', 'Cinta para uniones roscadas', 'rollo', 0.97),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005063', 'MA-039', 'MATERIAL', 'Sellante', 'u', 3.64),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005064', 'MO-014', 'MANO_OBRA', 'Inspector de obra (EO B3)', 'h', 4.76),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005065', 'MO-015', 'MANO_OBRA', 'Técnico Electromecánico  de construcción (EO D2)', 'h', 4.28),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005066', 'MA-040', 'MATERIAL', 'Base metálica para ventilador,incluye soporte y varilla roscada', 'u', 35.0),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005067', 'MA-041', 'MATERIAL', 'Tablero de control ventilador ON/OFF, manual y automático, programación diaria y semanal', 'u', 214.94),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005068', 'MA-042', 'MATERIAL', 'Perno galvanizado camisa larga 5/16 x 1 1/2"', 'u', 0.26),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005069', 'MA-043', 'MATERIAL', 'Manguera metálica anillada con recubrimiento de PVC Ø= ¾”.', 'm', 1.95),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005070', 'MA-044', 'MATERIAL', 'Filtro MERV 4', 'u', 58.64),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005071', 'MA-045', 'MATERIAL', 'Ventilador centrífugo de Extracción In Line de Acople Directo 660cfm@1,32swp; incluye motor', 'u', 917.86),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005072', 'MO-016', 'MANO_OBRA', 'Hojalatero (EO D2)', 'h', 4.28),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005073', 'MA-046', 'MATERIAL', 'Rejilla de puerta 16"x8"; blanca/aluminio; aletas fijas', 'u', 40.6),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005074', 'MA-047', 'MATERIAL', 'Tornillo autoroscante 1 1/4"x6mm', 'u', 0.03),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005075', 'MA-048', 'MATERIAL', 'Consola vertical de aleación de aluminio 6063; incluye 3 gases + 4 TE N +4TE R y accesorios', 'u', 2154.24),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005076', 'MA-049', 'MATERIAL', 'Suelda de plata al 15%', 'varilla', 8.5),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005077', 'MA-050', 'MATERIAL', 'Nitrógeno seco.', 'm3', 7.89),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005078', 'MA-051', 'MATERIAL', 'Unión EMT 3/4"', 'u', 0.65),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005079', 'MA-052', 'MATERIAL', 'Conector EMT 3/4"', 'u', 0.53),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005080', 'MA-053', 'MATERIAL', 'Tubo EMT 3/4"', 'u', 5.98),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005081', 'MA-054', 'MATERIAL', 'Abrazadera EMT 3/4"', 'u', 0.1),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005082', 'MA-055', 'MATERIAL', 'Pintura poliuretano', 'gal', 54.29),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005083', 'MA-056', 'MATERIAL', 'Caja cuadrada de paso 10x10cm', 'u', 1.33),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005084', 'MA-057', 'MATERIAL', 'Tapa metálica cuadrada 10 x 10', 'u', 0.39),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005085', 'MA-058', 'MATERIAL', 'Alambre galvanizado #18', 'Kg', 2.1),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005086', 'MA-059', 'MATERIAL', 'Fundas resistentes de color rojo', 'u', 0.3),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005087', 'MA-060', 'MATERIAL', 'Guantes de cuero', 'u', 3.84),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005088', 'MA-061', 'MATERIAL', 'Gafas de protección', 'u', 3.77),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005089', 'MA-062', 'MATERIAL', 'Mascarilla de protección', 'u', 2.6),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005090', 'MA-063', 'MATERIAL', 'Aserrín', 'Kg', 1.0),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005091', 'MA-064', 'MATERIAL', 'Pala', 'u', 12.99),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005092', 'MA-065', 'MATERIAL', 'Escobilla', 'u', 4.01),
  (_base, '0192f6c4-7c8a-7abc-8000-000000005093', 'MA-066', 'MATERIAL', 'Overol', 'u', 33.99);

INSERT INTO plantilla_apu (public_id, nombre, tipo, descripcion_rubro, unidad, snapshot_secciones) VALUES
  ('0192f6c4-7c8a-7abc-8000-000000002001', 'Retiro de pisos de porcelanato/cerámica (Sistema)', 'SISTEMA', 'Retiro de pisos de porcelanato/cerámica', 'm2',
   '{"secciones":[{"tipo":"EQUIPO","lineas":[{"esHerramientaMenor":true}]},{"tipo":"MANO_OBRA","lineas":[{"insumoCodigo":"MO-001","cantidad":0.1,"rendimiento":0.5,"precioOverride":null},{"insumoCodigo":"MO-002","cantidad":0.1,"rendimiento":0.5,"precioOverride":null}]},{"tipo":"MATERIAL","lineas":[]},{"tipo":"TRANSPORTE","lineas":[]}]}'),
  ('0192f6c4-7c8a-7abc-8000-000000002010', 'Replanteo y nivelación de terreno', 'SISTEMA', 'Replanteo y nivelación de terreno para obras civiles', 'm2',
   '{"secciones":[{"tipo":"EQUIPO","lineas":[{"esHerramientaMenor":true}]},{"tipo":"MANO_OBRA","lineas":[{"insumoCodigo":"MO-001","cantidad":0.1,"rendimiento":0.1},{"insumoCodigo":"MO-002","cantidad":1,"rendimiento":0.1}]},{"tipo":"MATERIAL","lineas":[]},{"tipo":"TRANSPORTE","lineas":[]}]}'),
  ('0192f6c4-7c8a-7abc-8000-000000002011', 'Contrapiso de hormigón simple', 'SISTEMA', 'Contrapiso de hormigón para edificaciones públicas', 'm2',
   '{"secciones":[{"tipo":"EQUIPO","lineas":[{"insumoCodigo":"EQ-011","cantidad":0.01,"rendimiento":0.1}]},{"tipo":"MANO_OBRA","lineas":[{"insumoCodigo":"MO-001","cantidad":0.1,"rendimiento":0.2},{"insumoCodigo":"MO-002","cantidad":1,"rendimiento":0.2}]},{"tipo":"MATERIAL","lineas":[{"insumoCodigo":"MA-035","cantidad":0.15,"rendimiento":1},{"insumoCodigo":"MA-036","cantidad":0.05,"rendimiento":1},{"insumoCodigo":"MA-003","cantidad":0.02,"rendimiento":1}]},{"tipo":"TRANSPORTE","lineas":[]}]}'),
  ('0192f6c4-7c8a-7abc-8000-000000002012', 'Mampostería con bloque de 15 cm', 'SISTEMA', 'Mampostería de bloque de hormigón para equipamiento comunitario', 'm2',
   '{"secciones":[{"tipo":"EQUIPO","lineas":[{"esHerramientaMenor":true}]},{"tipo":"MANO_OBRA","lineas":[{"insumoCodigo":"MO-001","cantidad":0.1,"rendimiento":0.8},{"insumoCodigo":"MO-002","cantidad":1,"rendimiento":0.8}]},{"tipo":"MATERIAL","lineas":[{"insumoCodigo":"MA-035","cantidad":0.1,"rendimiento":1},{"insumoCodigo":"MA-036","cantidad":0.03,"rendimiento":1}]},{"tipo":"TRANSPORTE","lineas":[]}]}'),
  ('0192f6c4-7c8a-7abc-8000-000000002013', 'Enlucido vertical interior', 'SISTEMA', 'Enlucido vertical interior con acabado fino', 'm2',
   '{"secciones":[{"tipo":"EQUIPO","lineas":[{"esHerramientaMenor":true}]},{"tipo":"MANO_OBRA","lineas":[{"insumoCodigo":"MO-001","cantidad":0.1,"rendimiento":0.35},{"insumoCodigo":"MO-002","cantidad":1,"rendimiento":0.35}]},{"tipo":"MATERIAL","lineas":[{"insumoCodigo":"MA-035","cantidad":0.08,"rendimiento":1},{"insumoCodigo":"MA-036","cantidad":0.025,"rendimiento":1},{"insumoCodigo":"MA-003","cantidad":0.01,"rendimiento":1}]},{"tipo":"TRANSPORTE","lineas":[]}]}'),
  ('0192f6c4-7c8a-7abc-8000-000000002014', 'Instalación de porcelanato en piso', 'SISTEMA', 'Instalación de porcelanato rectificado en pisos institucionales', 'm2',
   '{"secciones":[{"tipo":"EQUIPO","lineas":[{"insumoCodigo":"EQ-004","cantidad":0.01,"rendimiento":0.2}]},{"tipo":"MANO_OBRA","lineas":[{"insumoCodigo":"MO-005","cantidad":1,"rendimiento":0.45},{"insumoCodigo":"MO-002","cantidad":1,"rendimiento":0.45}]},{"tipo":"MATERIAL","lineas":[{"insumoCodigo":"MA-001","cantidad":4,"rendimiento":1},{"insumoCodigo":"MA-004","cantidad":1.05,"rendimiento":1},{"insumoCodigo":"MA-002","cantidad":0.15,"rendimiento":1}]},{"tipo":"TRANSPORTE","lineas":[]}]}'),
  ('0192f6c4-7c8a-7abc-8000-000000002015', 'Pintura de paredes interiores', 'SISTEMA', 'Pintura de paredes interiores en centros de salud y educación', 'm2',
   '{"secciones":[{"tipo":"EQUIPO","lineas":[{"esHerramientaMenor":true}]},{"tipo":"MANO_OBRA","lineas":[{"insumoCodigo":"MO-001","cantidad":0.1,"rendimiento":0.2},{"insumoCodigo":"MO-002","cantidad":1,"rendimiento":0.2}]},{"tipo":"MATERIAL","lineas":[{"insumoCodigo":"MA-055","cantidad":0.12,"rendimiento":1},{"insumoCodigo":"MA-014","cantidad":0.03,"rendimiento":1}]},{"tipo":"TRANSPORTE","lineas":[]}]}'),
  ('0192f6c4-7c8a-7abc-8000-000000002016', 'Desmontaje de puertas y ventanas', 'SISTEMA', 'Desmontaje de puertas y ventanas existentes, con retiro', 'u',
   '{"secciones":[{"tipo":"EQUIPO","lineas":[{"insumoCodigo":"EQ-010","cantidad":0.05,"rendimiento":0.5}]},{"tipo":"MANO_OBRA","lineas":[{"insumoCodigo":"MO-001","cantidad":0.1,"rendimiento":0.5},{"insumoCodigo":"MO-002","cantidad":1,"rendimiento":0.5}]},{"tipo":"MATERIAL","lineas":[]},{"tipo":"TRANSPORTE","lineas":[]}]}'),
  ('0192f6c4-7c8a-7abc-8000-000000002017', 'Instalación eléctrica de tomacorrientes', 'SISTEMA', 'Instalación eléctrica de tomacorrientes para edificio público', 'u',
   '{"secciones":[{"tipo":"EQUIPO","lineas":[{"insumoCodigo":"EQ-006","cantidad":0.01,"rendimiento":0.3}]},{"tipo":"MANO_OBRA","lineas":[{"insumoCodigo":"MO-008","cantidad":1,"rendimiento":0.3},{"insumoCodigo":"MO-009","cantidad":1,"rendimiento":0.3}]},{"tipo":"MATERIAL","lineas":[{"insumoCodigo":"MA-021","cantidad":0.25,"rendimiento":1},{"insumoCodigo":"MA-022","cantidad":0.05,"rendimiento":1},{"insumoCodigo":"MA-024","cantidad":3,"rendimiento":1}]},{"tipo":"TRANSPORTE","lineas":[]}]}'),
  ('0192f6c4-7c8a-7abc-8000-000000002018', 'Instalación de red hidrosanitaria', 'SISTEMA', 'Instalación de red hidrosanitaria en batería sanitaria', 'u',
   '{"secciones":[{"tipo":"EQUIPO","lineas":[{"esHerramientaMenor":true}]},{"tipo":"MANO_OBRA","lineas":[{"insumoCodigo":"MO-012","cantidad":1,"rendimiento":0.6},{"insumoCodigo":"MO-013","cantidad":1,"rendimiento":0.6}]},{"tipo":"MATERIAL","lineas":[{"insumoCodigo":"MA-037","cantidad":0.2,"rendimiento":1},{"insumoCodigo":"MA-038","cantidad":0.1,"rendimiento":1},{"insumoCodigo":"MA-039","cantidad":0.1,"rendimiento":1}]},{"tipo":"TRANSPORTE","lineas":[]}]}'),
  ('0192f6c4-7c8a-7abc-8000-000000002019', 'Acero inoxidable para pasamanos', 'SISTEMA', 'Fabricación e instalación de pasamanos de acero inoxidable', 'm',
   '{"secciones":[{"tipo":"EQUIPO","lineas":[{"insumoCodigo":"EQ-008","cantidad":0.05,"rendimiento":0.4}]},{"tipo":"MANO_OBRA","lineas":[{"insumoCodigo":"MO-015","cantidad":1,"rendimiento":0.4},{"insumoCodigo":"MO-002","cantidad":1,"rendimiento":0.4}]},{"tipo":"MATERIAL","lineas":[{"insumoCodigo":"MA-019","cantidad":1,"rendimiento":1},{"insumoCodigo":"MA-020","cantidad":2,"rendimiento":1},{"insumoCodigo":"MA-018","cantidad":0.02,"rendimiento":1}]},{"tipo":"TRANSPORTE","lineas":[]}]}'),
  ('0192f6c4-7c8a-7abc-8000-000000002020', 'Desalojo de escombros de obra', 'SISTEMA', 'Desalojo de escombros y limpieza de obra pública', 'm3',
   '{"secciones":[{"tipo":"EQUIPO","lineas":[{"insumoCodigo":"EQ-001","cantidad":0.1,"rendimiento":0.3},{"insumoCodigo":"EQ-002","cantidad":0.05,"rendimiento":0.3}]},{"tipo":"MANO_OBRA","lineas":[{"insumoCodigo":"MO-003","cantidad":1,"rendimiento":0.3},{"insumoCodigo":"MO-002","cantidad":1,"rendimiento":0.3}]},{"tipo":"MATERIAL","lineas":[]},{"tipo":"TRANSPORTE","lineas":[]}]}');

RAISE NOTICE 'Catálogo: 93 insumos y 12 plantillas de APU cargados';
END $catalogo$;
