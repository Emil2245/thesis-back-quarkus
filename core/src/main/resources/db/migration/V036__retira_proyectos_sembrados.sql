-- V036: quita los dos proyectos de prueba que V004 dejó en las cuentas de john y ana (plan 057).
-- El de ana no tenía ninguna versión de presupuesto y no se podía usar; el de john traía el cronograma
-- a medias. Los reemplazan los proyectos de ejemplo (plan 055).
-- Solo se borran si nadie los tocó: las filas con fecha deben conservar la de V004 y las demás, la huella
-- de su contenido. Con cualquier diferencia el proyecto se queda. Unos parámetros guardados sin ninguna
-- versión no calculan nada y no cuentan.
CREATE TEMP TABLE sembrado_intacto ON COMMIT DROP AS
SELECT p.id
FROM proyecto p
JOIN (VALUES ('0192f6c4-7c8a-7abc-8000-000000001101'::uuid, '05d0fbd1d68dcb389a051144add11a16'),
             ('0192f6c4-7c8a-7abc-8000-000000001102'::uuid, 'c82700ea3a8654af6ef6bd0e056ab70d')) AS v004(public_id, huella)
  ON v004.public_id = p.public_id
WHERE p.updated_at = p.created_at
  AND NOT EXISTS (SELECT 1 FROM parametros_proyecto x JOIN presupuesto v ON v.proyecto_id = x.proyecto_id
                  WHERE x.proyecto_id = p.id AND x.updated_at <> p.created_at)
  AND NOT EXISTS (SELECT 1 FROM base_insumos b JOIN insumo i ON i.base_id = b.id
                  WHERE b.proyecto_id = p.id AND (i.created_at, i.updated_at) <> (p.created_at, p.created_at))
  AND NOT EXISTS (SELECT 1 FROM presupuesto v
                  WHERE v.proyecto_id = p.id AND (v.created_at, v.updated_at) <> (p.created_at, p.created_at))
  AND NOT EXISTS (SELECT 1 FROM presupuesto v JOIN apu a ON a.presupuesto_id = v.id
                  WHERE v.proyecto_id = p.id AND (a.created_at, a.updated_at) <> (p.created_at, p.created_at))
  AND NOT EXISTS (SELECT 1 FROM presupuesto v JOIN cronograma c ON c.presupuesto_id = v.id
                  WHERE v.proyecto_id = p.id AND c.updated_at <> p.created_at)
  AND v004.huella = md5(
        COALESCE((SELECT string_agg(concat_ws('|', f.nombre, f.cargo, f.rol, f.orden), E'\n' ORDER BY f.id)
                  FROM firmante f WHERE f.proyecto_id = p.id), '')
     || COALESCE((SELECT string_agg(concat_ws('|', c.item, c.descripcion, c.orden), E'\n' ORDER BY c.id)
                  FROM presupuesto v JOIN capitulo c ON c.presupuesto_id = v.id WHERE v.proyecto_id = p.id), '')
     || COALESCE((SELECT string_agg(concat_ws('|', r.item, r.codigo, r.descripcion, r.unidad, r.cantidad, a.avance_por_periodo),
                                    E'\n' ORDER BY r.id)
                  FROM presupuesto v JOIN capitulo c ON c.presupuesto_id = v.id JOIN rubro r ON r.capitulo_id = c.id
                  LEFT JOIN actividad a ON a.rubro_id = r.id WHERE v.proyecto_id = p.id), '')
     || COALESCE((SELECT string_agg(concat_ws('|', d.descripcion, d.orden, d.cantidad, d.rendimiento, d.precio_unitario_tarifa),
                                    E'\n' ORDER BY d.id)
                  FROM presupuesto v JOIN apu a ON a.presupuesto_id = v.id JOIN apu_seccion s ON s.apu_id = a.id
                  JOIN apu_detalle d ON d.seccion_id = s.id WHERE v.proyecto_id = p.id), ''));

-- Mismo orden que ProyectoRepository.eliminarConContenido: no depende del orden de las claves foráneas.
DELETE FROM capitulo WHERE presupuesto_id IN
  (SELECT v.id FROM presupuesto v JOIN sembrado_intacto s ON s.id = v.proyecto_id);
DELETE FROM presupuesto WHERE proyecto_id IN (SELECT id FROM sembrado_intacto);
DELETE FROM proyecto WHERE id IN (SELECT id FROM sembrado_intacto);
