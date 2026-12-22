-- V028: % de herramienta menor propio de cada APU (plan 046).
-- NULL = el APU usa el del proyecto, que es lo que hacen todos los APU existentes.
ALTER TABLE apu
  ADD COLUMN porcentaje_herramienta_menor NUMERIC(5,4)
    CHECK (porcentaje_herramienta_menor BETWEEN 0 AND 1);
