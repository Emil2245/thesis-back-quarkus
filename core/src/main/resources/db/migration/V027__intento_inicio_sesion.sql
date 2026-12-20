-- Plan 045: límite de intentos de inicio de sesión. Un contador por correo (en minúsculas),
-- compartido por todas las réplicas de Core. La fila se borra con un inicio de sesión correcto.
CREATE TABLE intento_inicio_sesion (
    email           VARCHAR(254) PRIMARY KEY,
    fallos          INTEGER      NOT NULL CHECK (fallos >= 0),
    ventana_inicio  TIMESTAMPTZ  NOT NULL,
    bloqueado_hasta TIMESTAMPTZ
);
