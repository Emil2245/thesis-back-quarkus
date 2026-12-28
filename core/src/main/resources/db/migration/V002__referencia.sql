-- V002: lo mínimo para arrancar (plan 059). Las migraciones no crean usuarios, proyectos, insumos ni
-- plantillas: las cuentas de prueba van en scripts/cuentas-de-prueba.sh y lo demás en semillas/.

-- Unidades que se sugieren al usuario.
INSERT INTO unidad_catalogo (codigo, descripcion) VALUES
  ('m',      'metro'),
  ('m²',     'metro cuadrado'),
  ('m³',     'metro cúbico'),
  ('kg',     'kilogramo'),
  ('u',      'unidad'),
  ('gl',     'global'),
  ('lt',     'litro'),
  ('pto',    'punto'),
  ('m³·km',  'metro cúbico por kilómetro'),
  ('viaje',  'viaje'),
  ('h',      'hora');

-- La única fila de parámetros. Todos sus valores son los de fábrica que define la tabla.
INSERT INTO parametros_sistema (id) VALUES (1);

-- Anexo A. Los valores de CAMICON no se incluyen: falta confirmar su licencia.
INSERT INTO valor_referencia (clave, valor, descripcion, fuente) VALUES
  ('SBU', '450.00', 'Salario Básico Unificado USD/mes', 'Ministerio del Trabajo 2023'),
  ('APORTE_PATRONAL', '12.15', 'Aporte patronal IESS %', 'IESS 2023'),
  ('FAS', '1.538', 'Factor de ajuste salarial (360/234)', 'v1.1 Anexo A'),
  ('HORAS_OPERACION_ANUAL', '1800', 'Referencia h/año equipos', 'v1.1 Anexo A');
