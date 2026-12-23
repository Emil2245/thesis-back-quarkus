-- V031: pesos y avances con 8 decimales, y cronograma publicado de Tulcán (plan 047).
-- Generado por thesis-docs/scripts/genera_migracion_cronograma_tulcan.py; no editar a mano.
-- Con 4 decimales, los importes de un mes se desviaban hasta 14 dólares.
ALTER TABLE actividad ALTER COLUMN peso_ponderado TYPE NUMERIC(11,8);

-- V015 había repartido los 298 rubros en 12 meses inventados. Se reemplazan por los 6 meses del
-- cronograma firmado de COTO-CSB-TU-2025-001: porcentaje de cada actividad por mes, aplicado a los
-- rubros que agrupa. Solo si ninguna actividad se reprogramó desde la siembra. El recálculo que
-- pide V030 ajusta después los pesos a los precios vigentes y conserva estas proporciones.
CREATE TEMP TABLE cmt_cronograma ON COMMIT DROP AS
WITH actuales AS (
    SELECT a.id, a.cronograma_id, a.avance_por_periodo, p.proyecto_id,
           ((row_number() OVER (ORDER BY string_to_array(r.item, '.')::int[], r.id) * 12
             + count(*) OVER () - 1) / count(*) OVER ())::text AS mes_sembrado
    FROM actividad a
    JOIN cronograma cr ON cr.id = a.cronograma_id
    JOIN presupuesto p ON p.id = cr.presupuesto_id
    JOIN proyecto pr ON pr.id = p.proyecto_id
    JOIN rubro r ON r.id = a.rubro_id
    WHERE pr.nombre_proyecto = 'Cetro Médico Tulcán'
      AND pr.codigo = 'CMT-2023'
      AND p.version = 1
      AND cr.unidad_tiempo = 'MES'
      AND cr.numero_periodos = 12
)
SELECT cronograma_id, proyecto_id
FROM actuales
GROUP BY cronograma_id, proyecto_id
HAVING count(*) = 298
   AND bool_and(avance_por_periodo ? mes_sembrado
                AND avance_por_periodo - mes_sembrado = '{}'::jsonb);

WITH oficial(porcentajes, items) AS (
    VALUES
    ('{"1": 100}'::jsonb, '{1.1.1,1.1.2,1.1.3,1.1.4,1.1.5,1.1.6,1.1.7,1.1.8,1.1.9,1.1.10,1.1.11,1.1.12,1.1.13,1.1.14,1.1.15,1.1.16,1.1.17}'::text[]), -- Derrocamiento, retiros y desmontajes
    ('{"1": 60, "2": 40}'::jsonb, '{1.2.1,1.2.2,1.10.8,1.10.9,1.10.10,1.10.11,7.1,7.2,7.3,7.4,7.5,7.6,7.7,7.8,7.9,7.10,7.11,7.12,7.13,7.14,7.15,7.16}'::text[]), -- Contrapiso-sistema estructural
    ('{"2": 30, "3": 30, "4": 40}'::jsonb, '{1.2.3,1.3.1,1.3.2,1.3.3,1.4.1,1.4.2,1.4.3}'::text[]), -- Mamposteria y enlucidos
    ('{"4": 20, "5": 20, "6": 60}'::jsonb, '{1.5.1,1.5.2,1.5.3,1.5.4,1.5.5,1.5.6,1.5.7,1.5.8}'::text[]), -- Recubrimientos pared
    ('{"2": 30, "4": 20, "6": 50}'::jsonb, '{1.6.1,1.6.2,1.6.3,1.6.4,1.6.5,1.6.6,1.6.7,1.6.8,1.6.9,1.6.10}'::text[]), -- Pisos
    ('{"5": 30, "6": 70}'::jsonb, '{1.7.1,1.7.2,1.7.3,1.7.4,1.7.5,1.7.6,1.7.7,1.7.8,1.7.9,1.7.10,1.7.11,1.7.12,1.7.13,1.7.14,1.7.15,1.7.16,1.7.17,1.7.18,1.7.19,1.7.20,1.7.21,1.7.22,1.7.23,1.7.24,1.7.25,1.7.26}'::text[]), -- Carpinteria metal-madera
    ('{"5": 40, "6": 60}'::jsonb, '{1.8.1}'::text[]), -- Cielo raso
    ('{"6": 100}'::jsonb, '{1.9.1,1.9.2,1.9.3,1.9.4,1.9.5,1.9.6,1.9.7,1.9.8,1.9.9,1.9.10,1.9.11,1.9.12}'::text[]), -- Piezas sanitarias
    ('{"5": 25, "6": 75}'::jsonb, '{1.10.1,1.10.2,1.10.3,1.10.4,1.10.5,1.10.6,1.10.7,1.10.12,1.11.1,1.11.2}'::text[]), -- Varios
    ('{"2": 100}'::jsonb, '{1.12.1,1.12.2,1.12.3,1.12.4,1.12.5}'::text[]), -- Obra civil electrica
    ('{"3": 10, "4": 20, "5": 50, "6": 20}'::jsonb, '{2.1,2.2,2.3,2.4,2.5,2.6,2.7,2.8,2.9,2.10,2.11,2.12,2.13,2.14,2.15,2.16,2.17,2.18,2.19,2.20,2.21,2.22,2.23,2.24,2.25,2.26,2.27,2.28,2.29,2.30,2.31,2.32,2.33,2.34,2.35,2.36,2.37,2.38,2.39,2.40,2.41,2.42,2.43,2.44,2.45,2.46,2.47,2.48,2.49,2.50,2.51}'::text[]), -- Sistema electrico
    ('{"4": 25, "5": 35, "6": 40}'::jsonb, '{3.1.1,3.1.2,3.1.3,3.1.4,3.1.5,3.1.6,3.1.7,3.2.1,3.2.2,3.2.3,3.2.4,3.2.5,3.2.6,3.2.7,3.3.1,3.3.2,3.4.1,3.4.2,3.4.3,3.5.1,3.5.2,3.5.3,3.5.4,3.5.5,3.5.6,3.5.7}'::text[]), -- Sistemas electronicos
    ('{"1": 60, "2": 40}'::jsonb, '{4.1.1,4.1.2,4.1.3,4.1.4,4.1.5,4.1.6,4.1.7,4.1.8,4.1.9,4.1.10,4.1.11,4.1.12,4.1.13,4.1.14,4.1.15,4.1.16,4.1.17,4.1.18}'::text[]), -- Sistema sanitario-pluvial
    ('{"2": 70, "3": 30}'::jsonb, '{4.2.1,4.2.2,4.2.3,4.2.4,4.2.5,4.2.6,4.2.7,4.2.8,4.2.9,4.2.10,4.2.11,4.2.12,4.2.13,4.2.14,4.2.15,4.2.16,4.2.17,4.2.18,4.2.19,4.2.20,4.2.21,4.2.22,4.2.23,4.2.24,4.2.25}'::text[]), -- Sistema hidraulico
    ('{"4": 25, "5": 10, "6": 65}'::jsonb, '{5.1.1.1,5.1.1.2,5.1.1.3,5.1.1.4,5.1.1.5,5.1.1.6,5.1.1.7,5.1.2.1,5.1.2.2,5.1.2.3,5.1.2.4,5.1.3.1,5.1.3.2,5.1.3.3,5.1.3.4,5.1.3.5,5.1.4.1,5.1.4.2,5.1.4.3,5.1.4.4,5.1.4.5,5.1.4.6}'::text[]), -- Aire acondicionado-ventilacion
    ('{"4": 10, "5": 10, "6": 80}'::jsonb, '{5.2.1,5.2.2,5.2.3,5.2.4,5.2.5,5.2.6,5.2.7,5.2.8,5.2.9,5.2.10,5.2.11,5.2.12,5.2.13,5.2.14,5.2.15,5.2.16,5.2.17,5.2.18,5.2.19,5.2.20,5.2.21,5.2.22}'::text[]), -- Gases medicinales
    ('{"5": 100}'::jsonb, '{5.3.1,5.3.2,5.3.3,5.3.4,5.3.5,5.3.6,5.3.7,5.3.8}'::text[]), -- Contra incendios
    ('{"1": 100}'::jsonb, '{6.1,6.2,6.3,6.4,6.5,6.6,6.7,6.8}'::text[]) -- Medio ambiente y seguridad
), pesos AS (
    SELECT a.id, r.item, round(r.precio_total * 100 / p.total, 8) AS peso
    FROM actividad a
    JOIN cmt_cronograma c ON c.cronograma_id = a.cronograma_id
    JOIN rubro r ON r.id = a.rubro_id
    JOIN capitulo ca ON ca.id = r.capitulo_id
    JOIN presupuesto p ON p.id = ca.presupuesto_id
), partes AS (
    SELECT w.id, w.peso, e.mes::int AS mes, round(w.peso * e.pct::numeric / 100, 8) AS valor,
           max(e.mes::int) OVER (PARTITION BY w.id) AS ultimo
    FROM pesos w
    JOIN oficial o ON w.item = ANY (o.items)
    CROSS JOIN LATERAL jsonb_each_text(o.porcentajes) e(mes, pct)
), mapas AS (
    -- El último mes recibe lo que falte para que la suma sea el peso exacto.
    SELECT id, peso, jsonb_object_agg(mes::text, (CASE WHEN mes = ultimo
                THEN valor + peso - total ELSE valor END)::numeric(11,8)::text) AS mapa
    FROM (SELECT *, sum(valor) OVER (PARTITION BY id) AS total FROM partes) s
    GROUP BY id, peso
)
UPDATE actividad a
SET peso_ponderado = m.peso, avance_por_periodo = m.mapa
FROM mapas m
WHERE a.id = m.id;

UPDATE cronograma SET numero_periodos = 6
WHERE id IN (SELECT cronograma_id FROM cmt_cronograma);

UPDATE proyecto SET plazo_ejecucion = 6
WHERE id IN (SELECT proyecto_id FROM cmt_cronograma) AND plazo_ejecucion = 12 AND plazo_unidad = 'MES';
