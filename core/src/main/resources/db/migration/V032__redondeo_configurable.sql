-- V032: regla de redondeo por proyecto (plan 048).
-- NULL = ese paso no se redondea. Los valores por defecto son la regla que ya usaban todos los
-- proyectos (plan 046), así que ninguno cambia sus cifras.
ALTER TABLE parametros_proyecto
  ADD COLUMN redondeo_costo_hora      SMALLINT CHECK (redondeo_costo_hora BETWEEN 2 AND 5),
  ADD COLUMN redondeo_costo_fila      SMALLINT DEFAULT 2 CHECK (redondeo_costo_fila BETWEEN 2 AND 5),
  ADD COLUMN redondeo_subtotales      SMALLINT CHECK (redondeo_subtotales BETWEEN 2 AND 5),
  ADD COLUMN redondeo_costo_directo   SMALLINT CHECK (redondeo_costo_directo BETWEEN 2 AND 5),
  ADD COLUMN redondeo_costo_indirecto SMALLINT DEFAULT 2 CHECK (redondeo_costo_indirecto BETWEEN 2 AND 5),
  ADD COLUMN redondeo_precio_unitario SMALLINT NOT NULL DEFAULT 2 CHECK (redondeo_precio_unitario BETWEEN 2 AND 5),
  ADD COLUMN redondeo_renglon         SMALLINT CHECK (redondeo_renglon BETWEEN 2 AND 5),
  -- Un 5 exacto al final: HALF_UP hacia arriba, HALF_EVEN al par.
  ADD COLUMN redondeo_empates         VARCHAR(9) NOT NULL DEFAULT 'HALF_UP'
    CHECK (redondeo_empates IN ('HALF_UP', 'HALF_EVEN'));

-- El precio unitario ya no es siempre el costo total. Se guarda porque redondear el costo total
-- guardado (6 decimales) redondearía dos veces.
ALTER TABLE apu ADD COLUMN precio_unitario NUMERIC(14,6) NOT NULL DEFAULT 0;
UPDATE apu a
SET precio_unitario = COALESCE((SELECT r.precio_unitario FROM rubro r WHERE r.apu_id = a.id), a.costo_total);

-- Hay ofertas con 12.7998 % de indirectos (0.127998). Los CHECK de rango se conservan.
ALTER TABLE parametros_sistema
  ALTER COLUMN porcentaje_herramienta_menor TYPE NUMERIC(7,6),
  ALTER COLUMN porcentaje_indirecto TYPE NUMERIC(7,6);
ALTER TABLE parametros_proyecto
  ALTER COLUMN porcentaje_herramienta_menor TYPE NUMERIC(7,6),
  ALTER COLUMN porcentaje_indirecto TYPE NUMERIC(7,6);
ALTER TABLE presupuesto
  ALTER COLUMN porcentaje_indirecto TYPE NUMERIC(7,6);
ALTER TABLE apu
  ALTER COLUMN porcentaje_herramienta_menor TYPE NUMERIC(7,6),
  ALTER COLUMN porcentaje_indirecto TYPE NUMERIC(7,6);
