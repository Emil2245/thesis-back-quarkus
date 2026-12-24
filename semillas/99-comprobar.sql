-- Última parte de scripts/cargar-ejemplos.sh: dice cuántos ejemplos quedan disponibles para copiar (plan 055).
-- Un ejemplo desmarcado por su dueño solo se avisa. Si no se ve por otra causa, falla y no se carga nada.
-- Una semilla nueva se añade a la lista, con el identificador fijo de su proyecto.

DO $comprobar$
DECLARE
  _correo TEXT := current_setting('ejemplos.cuenta');
  _e RECORD;
  _disponibles INT := 0;
  _total INT := 0;
  _fallos TEXT := '';
BEGIN
FOR _e IN
  SELECT v.codigo, y.id, u.email, u.rol = 'SUPER_ADMIN' AND u.activo AS dueno_valido,
    EXISTS (SELECT 1 FROM proyecto o JOIN usuario d ON d.id = o.usuario_id
      WHERE o.disponible_para_copiar AND d.rol = 'SUPER_ADMIN' AND d.activo
        AND (o.id = y.id OR (o.codigo = v.codigo AND lower(d.email) = lower(_correo)))) AS disponible
  FROM (VALUES
    ('CMT-2023', '0192f6c4-7c8a-7abc-8001-010000000001'::uuid),
    ('LICO-UPEC-2026-004', '0192f6c4-7c8a-7abc-8002-010000000001'),
    ('RE-CEP-UPEC-2025-014', '0192f6c4-7c8a-7abc-8003-010000000001')
  ) v(codigo, public_id)
  LEFT JOIN proyecto y ON y.public_id = v.public_id
  LEFT JOIN usuario u ON u.id = y.usuario_id
  ORDER BY v.public_id
LOOP
  _total := _total + 1;
  IF _e.disponible THEN
    _disponibles := _disponibles + 1;
  ELSIF _e.id IS NULL THEN
    _fallos := _fallos || format(E'\n%s: otro proyecto de %s usa ese código y no está marcado. '
      'Cámbiele el código o márquelo.', _e.codigo, _correo);
  ELSIF NOT _e.dueno_valido THEN
    _fallos := _fallos || format(E'\n%s: ya está cargado en %s, que no es un SUPER_ADMIN activo. '
      'Devuélvale el rol o borre ese proyecto.', _e.codigo, _e.email);
  ELSE
    RAISE NOTICE '%: % lo retiró de los ejemplos; se queda así', _e.codigo, _e.email;
  END IF;
END LOOP;
IF _fallos <> '' THEN
  RAISE EXCEPTION 'No se cargó nada: hay ejemplos que nadie vería.%', _fallos;
END IF;
RAISE NOTICE 'Disponibles para copiar: % de %', _disponibles, _total;
END $comprobar$;
