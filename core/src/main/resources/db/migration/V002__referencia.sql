-- V002: lo mínimo para arrancar (plan 059). Las migraciones no crean usuarios, proyectos, insumos ni
-- plantillas: las cuentas de prueba van en scripts/cuentas-de-prueba.sh y lo demás en semillas/.

-- Unidades de referencia: todas las que usan los tres documentos de semillas/, escritas como ellos, y gl y viaje.
-- Hoy ninguna ruta ni pantalla las ofrece; sirven para comprobar los datos que se cargan. m2 y m3 van solo así, sin
-- superíndices. Un documento escribe gln y otro gal: se admiten las dos, porque el dato publicado no se cambia
-- (plan 060). Van en minúscula; Kg, U y L son kg, u y l.
INSERT INTO unidad_catalogo (codigo, descripcion) VALUES
  ('h',       'hora'),
  ('m',       'metro'),
  ('km',      'kilómetro'),
  ('m2',      'metro cuadrado'),
  ('m3',      'metro cúbico'),
  ('m3-km',   'metro cúbico por kilómetro'),
  ('kg',      'kilogramo'),
  ('lb',      'libra'),
  ('l',       'litro'),
  ('lt',      'litro'),
  ('litro',   'litro'),
  ('gal',     'galón'),
  ('gln',     'galón'),
  ('cc',      'centímetro cúbico'),
  ('u',       'unidad'),
  ('pto',     'punto'),
  ('gl',      'global'),
  ('glb',     'global'),
  ('viaje',   'viaje'),
  ('saco',    'saco'),
  ('sacos',   'saco'),
  ('funda',   'funda'),
  ('cja',     'caja'),
  ('rollo',   'rollo'),
  ('roll',    'rollo'),
  ('hoja',    'hoja'),
  ('plancha', 'plancha'),
  ('tubo',    'tubo'),
  ('varilla', 'varilla');

-- La única fila de parámetros. Todos sus valores son los de fábrica que define la tabla.
INSERT INTO parametros_sistema (id) VALUES (1);

-- Anexo A. Los valores de CAMICON no se incluyen: falta confirmar su licencia.
INSERT INTO valor_referencia (clave, valor, descripcion, fuente) VALUES
  ('SBU', '450.00', 'Salario Básico Unificado USD/mes', 'Ministerio del Trabajo 2023'),
  ('APORTE_PATRONAL', '12.15', 'Aporte patronal IESS %', 'IESS 2023'),
  ('FAS', '1.538', 'Factor de ajuste salarial (360/234)', 'v1.1 Anexo A'),
  ('HORAS_OPERACION_ANUAL', '1800', 'Referencia h/año equipos', 'v1.1 Anexo A');
