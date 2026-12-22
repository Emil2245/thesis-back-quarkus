-- V030: la regla de redondeo cambió (plan 046) y los costos guardados siguen la anterior.
-- La aplicación recalcula al arrancar los proyectos de esta lista y los va quitando (RecalculoPendiente).
CREATE TABLE recalculo_pendiente (
  proyecto_id BIGINT PRIMARY KEY REFERENCES proyecto(id) ON DELETE CASCADE
);

-- Se excluyen los proyectos de ejemplo cuyos APU tienen un precio escrito a mano y ninguna fila:
-- recalcularlos los dejaría en cero.
INSERT INTO recalculo_pendiente (proyecto_id)
SELECT pr.id FROM proyecto pr
WHERE NOT EXISTS (
  SELECT 1 FROM presupuesto p
  JOIN apu a ON a.presupuesto_id = p.id
  LEFT JOIN rubro r ON r.apu_id = a.id
  WHERE p.proyecto_id = pr.id
    AND (a.costo_total > 0 OR r.precio_unitario > 0)
    AND NOT EXISTS (SELECT 1 FROM apu_seccion s JOIN apu_detalle d ON d.seccion_id = s.id WHERE s.apu_id = a.id)
);
