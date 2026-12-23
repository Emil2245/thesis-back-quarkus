-- V033: marca como revisado el cronograma publicado de Tulcán.
-- V004 lo sembró revisado, pero con el total impreso (395115.32) y antes de que existiera la huella
-- del presupuesto (V009). Por eso salía siempre como desactualizado.
-- Los valores son los del presupuesto publicado, después del recálculo que pide V030. La huella es la
-- de PresupuestoFingerprint; TulcanRecalculoCompletoIT la comprueba. Si alguien cambió ese
-- presupuesto, no coincide y el aviso sigue saliendo. No toca una revisión hecha desde la aplicación.
UPDATE cronograma cr
SET total_general_revisado = 395115.315500,
    presupuesto_fingerprint_revisado = '23048f946a611fa941569ede382070ec6555134fb0ff7693ee975606f8e0e706',
    fecha_revision = now()
FROM presupuesto p
JOIN proyecto pr ON pr.id = p.proyecto_id
WHERE p.id = cr.presupuesto_id
  AND pr.nombre_proyecto = 'Cetro Médico Tulcán'
  AND pr.codigo = 'CMT-2023'
  AND p.version = 1
  AND cr.numero_periodos = 6
  AND cr.presupuesto_fingerprint_revisado IS NULL;
