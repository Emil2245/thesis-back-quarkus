-- Las tres cuentas de prueba (plan 059). Lo ejecuta scripts/cuentas-de-prueba.sh; una cuenta que ya existe no
-- se toca. Las claves públicas y su uso están en docs/04-SEED-ESCENARIOS.md §1.2; CuentasSembradas.java conoce
-- estos hashes y, en producción, no deja entrar a un administrador que conserve el suyo.
-- La clave propia del administrador, si la hay, llega en el parámetro de sesión cuentas.clave_admin.

DO $cuentas$
DECLARE
  _clave TEXT := current_setting('cuentas.clave_admin', true);
  _hash_admin TEXT := '$2a$10$ICytk6EFWtI9yMIFLMXDYu1EuYl1ArC8j/iz6/k/pbjJ3VN86MtNW';
  _hash_demo CONSTANT TEXT := '$2a$10$/G0fi1F1UeHBY4EKawPVxOyZyMNSrfCW7tRW/SCGA86VGIHRUB4.i';
  _cuenta RECORD;
BEGIN
IF _clave <> '' THEN
  -- pgcrypto solo hace falta para este hash. Si no estaba, se quita: el esquema queda como lo dejan las migraciones.
  IF EXISTS (SELECT 1 FROM pg_extension WHERE extname = 'pgcrypto') THEN
    _hash_admin := crypt(_clave, gen_salt('bf', 10));
  ELSE
    CREATE EXTENSION pgcrypto;
    _hash_admin := crypt(_clave, gen_salt('bf', 10));
    DROP EXTENSION pgcrypto;
  END IF;
END IF;

FOR _cuenta IN
  SELECT * FROM (VALUES
    (1, '0192f6c4-7c8a-7abc-8000-000000001003'::uuid, 'Admin', 'admin@uce.edu.ec', _hash_admin, 'SUPER_ADMIN'),
    (2, '0192f6c4-7c8a-7abc-8000-000000001001', 'John Doe', 'john@uce.edu.ec', _hash_demo, 'USUARIO'),
    (3, '0192f6c4-7c8a-7abc-8000-000000001002', 'Ana de Armas', 'ana@gmail.com', _hash_demo, 'USUARIO')
  ) v(orden, public_id, nombre, email, password_hash, rol)
  ORDER BY orden
LOOP
  INSERT INTO usuario (public_id, nombre, email, password_hash, rol, email_verificado, activo)
  SELECT _cuenta.public_id, _cuenta.nombre, _cuenta.email, _cuenta.password_hash, _cuenta.rol, TRUE, TRUE
  WHERE NOT EXISTS (SELECT 1 FROM usuario WHERE lower(email) = _cuenta.email)
  ON CONFLICT DO NOTHING;
  IF FOUND THEN
    RAISE NOTICE '%: creada (%)', _cuenta.email, _cuenta.rol;
  ELSE
    RAISE NOTICE '%: ya existía; no se toca', _cuenta.email;
  END IF;
END LOOP;
END $cuentas$;
