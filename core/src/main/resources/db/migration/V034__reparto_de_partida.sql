-- V034: reparto de partida de cada actividad (plan 051).
-- Al recalcular se escalaba el resultado del recálculo anterior y los restos del redondeo se
-- acumulaban. Ahora se escala siempre desde el reparto que había la última vez que alguien lo fijó.
-- NULL = el avance actual es el de partida. Por eso no hace falta rellenar los datos existentes.
ALTER TABLE actividad
  ADD COLUMN avance_partida JSONB,
  ADD COLUMN peso_partida   NUMERIC(11,8),
  ADD CONSTRAINT chk_actividad_partida CHECK ((avance_partida IS NULL) = (peso_partida IS NULL));
