-- V001: esquema completo (plan 059). Sustituye a las migraciones V001–V036; su historia está en git.
-- Diseño: thesis-docs/plan/architecture/06-database-schema.md.
--
-- Convenciones: tablas en singular; enumerados como VARCHAR con CHECK; claves internas BIGINT IDENTITY;
-- `public_id` UUIDv7 en lo que se ve por la API; dinero NUMERIC(14,6); porcentajes como fracción (0.18 = 18 %).
--
-- El orden de las tablas importa: PostgreSQL ejecuta las cascadas en el orden en que se crearon las claves
-- foráneas (plan 056).

-- =====================================================================================================
-- Búsqueda de texto en español sin distinguir tildes (plantillas de APU)
-- =====================================================================================================
CREATE EXTENSION IF NOT EXISTS unaccent;

-- Puede existir ya: el `clean` de Flyway que usan las pruebas no la borra siempre.
DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_ts_config WHERE cfgname = 'spanish_unaccent') THEN
    CREATE TEXT SEARCH CONFIGURATION public.spanish_unaccent (COPY = pg_catalog.spanish);
  END IF;
END
$$;

ALTER TEXT SEARCH CONFIGURATION public.spanish_unaccent
  ALTER MAPPING FOR asciiword, asciihword, hword_asciipart, word, hword, hword_part
  WITH unaccent, spanish_stem;

-- =====================================================================================================
-- Usuarios y sesiones
-- =====================================================================================================
CREATE TABLE usuario (
  id                   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  public_id            UUID         NOT NULL UNIQUE DEFAULT uuidv7(),
  nombre               VARCHAR(200) NOT NULL,
  email                VARCHAR(320) NOT NULL UNIQUE,
  password_hash        VARCHAR(72)  NOT NULL,
  rol                  VARCHAR(12)  NOT NULL DEFAULT 'USUARIO' CHECK (rol IN ('USUARIO','SUPER_ADMIN')),
  email_verificado     BOOLEAN      NOT NULL DEFAULT FALSE,
  activo               BOOLEAN      NOT NULL DEFAULT TRUE,
  created_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
  -- Consentimiento LOPDP. NULL en las cuentas que no pasaron por el registro.
  politica_aceptada_en TIMESTAMPTZ,
  politica_version     VARCHAR(20)
);

CREATE TABLE refresh_token (
  id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  usuario_id  BIGINT      NOT NULL REFERENCES usuario(id) ON DELETE CASCADE,
  token_hash  VARCHAR(64) NOT NULL UNIQUE,
  expira_en   TIMESTAMPTZ NOT NULL,
  revocado_en TIMESTAMPTZ,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE token_usuario (
  id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  usuario_id    BIGINT      NOT NULL REFERENCES usuario(id) ON DELETE CASCADE,
  tipo          VARCHAR(20) NOT NULL
                CHECK (tipo IN ('VERIFICACION_EMAIL','RESET_PASSWORD','INVITACION','CAMBIO_EMAIL')),
  token_hash    VARCHAR(64) NOT NULL UNIQUE,
  email_destino VARCHAR(320),
  expira_en     TIMESTAMPTZ NOT NULL,
  usado_en      TIMESTAMPTZ,
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- =====================================================================================================
-- Proyectos
-- =====================================================================================================
CREATE TABLE plantilla_proyecto (
  id                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  public_id           UUID        NOT NULL UNIQUE DEFAULT uuidv7(),
  usuario_id          BIGINT      REFERENCES usuario(id) ON DELETE CASCADE,
  nombre              TEXT        NOT NULL,
  fecha_creacion      TIMESTAMPTZ NOT NULL DEFAULT now(),
  snapshot_estructura JSONB       NOT NULL,
  descripcion         TEXT,
  tipo                VARCHAR(10) NOT NULL DEFAULT 'PERSONAL' CHECK (tipo IN ('SISTEMA','PERSONAL')),
  CONSTRAINT ck_plantilla_proyecto_tipo_dueno
    CHECK ((tipo = 'SISTEMA' AND usuario_id IS NULL)
        OR (tipo = 'PERSONAL' AND usuario_id IS NOT NULL))
);

CREATE TABLE proyecto (
  id                           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  public_id                    UUID         NOT NULL UNIQUE DEFAULT uuidv7(),
  usuario_id                   BIGINT       NOT NULL REFERENCES usuario(id) ON DELETE RESTRICT,
  nombre_proyecto              TEXT         NOT NULL,
  codigo                       VARCHAR(50),
  descripcion                  TEXT,
  anio                         SMALLINT     NOT NULL,
  fecha_inicio                 DATE,
  plazo_ejecucion              SMALLINT     CHECK (plazo_ejecucion > 0),
  plazo_unidad                 VARCHAR(10)  CHECK (plazo_unidad IN ('SEMANA','MES')),
  estado                       VARCHAR(12)  NOT NULL DEFAULT 'BORRADOR'
                               CHECK (estado IN ('BORRADOR','EN_PROCESO','FINALIZADO')),
  direccion_institucional      VARCHAR(200) NOT NULL,
  subdireccion_institucional   VARCHAR(200),
  logo                         BYTEA,
  titulo_et_1                  TEXT,
  titulo_et_2                  TEXT,
  plantilla_proyecto_origen_id BIGINT       REFERENCES plantilla_proyecto(id) ON DELETE SET NULL,
  created_at                   TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at                   TIMESTAMPTZ  NOT NULL DEFAULT now(),
  -- Solo cuenta si el dueño es un SUPER_ADMIN activo (plan 055).
  disponible_para_copiar       BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE TABLE firmante (
  id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  public_id   UUID         NOT NULL UNIQUE DEFAULT uuidv7(),
  proyecto_id BIGINT       NOT NULL REFERENCES proyecto(id) ON DELETE CASCADE,
  nombre      VARCHAR(200) NOT NULL,
  cargo       VARCHAR(300) NOT NULL,
  rol         VARCHAR(12)  NOT NULL CHECK (rol IN ('CONSOLIDADO','APROBADO')),
  orden       SMALLINT     NOT NULL,
  UNIQUE (proyecto_id, rol, orden)
);

-- =====================================================================================================
-- Parámetros. Los del sistema son una sola fila; cada proyecto nuevo se lleva una copia.
-- El % de herramienta menor y el de indirectos admiten 6 decimales: hay ofertas con 12.7998 % (0.127998).
-- =====================================================================================================
CREATE TABLE parametros_sistema (
  id                             SMALLINT PRIMARY KEY CHECK (id = 1),
  porcentaje_herramienta_menor   NUMERIC(7,6) NOT NULL DEFAULT 0.0500,
  porcentaje_indirecto           NUMERIC(7,6),
  iva                            NUMERIC(5,4) NOT NULL DEFAULT 0.1500,
  rango_hm_min                   NUMERIC(5,4) NOT NULL DEFAULT 0.0000,
  rango_hm_max                   NUMERIC(5,4) NOT NULL DEFAULT 0.2000,
  rango_ci_min                   NUMERIC(5,4) NOT NULL DEFAULT 0.0000,
  rango_ci_max                   NUMERIC(5,4) NOT NULL DEFAULT 1.0000,
  rango_descuento_min            NUMERIC(5,4) NOT NULL DEFAULT 0.0000,
  rango_descuento_max            NUMERIC(5,4) NOT NULL DEFAULT 0.5000,
  rango_iva_min                  NUMERIC(5,4) NOT NULL DEFAULT 0.0000,
  rango_iva_max                  NUMERIC(5,4) NOT NULL DEFAULT 0.3000,
  moneda                         VARCHAR(10)  NOT NULL DEFAULT 'USD',
  mostrar_secciones_vacias       BOOLEAN      NOT NULL DEFAULT TRUE,
  sufijos_seccion_activos        BOOLEAN      NOT NULL DEFAULT TRUE,
  mostrar_subtotales_seccion     BOOLEAN      NOT NULL DEFAULT TRUE,
  mostrar_subtotales_pie         BOOLEAN      NOT NULL DEFAULT FALSE,
  mostrar_nombre_proyecto_header BOOLEAN      NOT NULL DEFAULT FALSE,
  enumerar_apus                  BOOLEAN      NOT NULL DEFAULT FALSE,
  mensaje_footer                 TEXT         NOT NULL DEFAULT 'Este precio no incluye IVA',
  modo_codigo_rubro              VARCHAR(12)  NOT NULL DEFAULT 'AUTOGENERADO'
                                 CHECK (modo_codigo_rubro IN ('AUTOGENERADO','MANUAL')),
  updated_at                     TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE parametros_proyecto (
  proyecto_id                    BIGINT PRIMARY KEY REFERENCES proyecto(id) ON DELETE CASCADE,
  porcentaje_herramienta_menor   NUMERIC(7,6) NOT NULL DEFAULT 0.0500,
  porcentaje_indirecto           NUMERIC(7,6),
  iva                            NUMERIC(5,4) NOT NULL DEFAULT 0.1500,
  moneda                         VARCHAR(10)  NOT NULL DEFAULT 'USD',
  mostrar_secciones_vacias       BOOLEAN      NOT NULL DEFAULT TRUE,
  sufijos_seccion_activos        BOOLEAN      NOT NULL DEFAULT TRUE,
  mostrar_subtotales_seccion     BOOLEAN      NOT NULL DEFAULT TRUE,
  mostrar_subtotales_pie         BOOLEAN      NOT NULL DEFAULT FALSE,
  mostrar_nombre_proyecto_header BOOLEAN      NOT NULL DEFAULT FALSE,
  enumerar_apus                  BOOLEAN      NOT NULL DEFAULT FALSE,
  mensaje_footer                 TEXT         NOT NULL DEFAULT 'Este precio no incluye IVA',
  modo_codigo_rubro              VARCHAR(12)  NOT NULL DEFAULT 'AUTOGENERADO'
                                 CHECK (modo_codigo_rubro IN ('AUTOGENERADO','MANUAL')),
  updated_at                     TIMESTAMPTZ  NOT NULL DEFAULT now(),
  -- Sin esto, el % de indirectos es el mismo para todos los APU del proyecto.
  ci_individual_habilitado       BOOLEAN      NOT NULL DEFAULT FALSE,
  -- Regla de redondeo (plan 048): decimales con que se cierra cada paso; NULL = ese paso no se redondea.
  redondeo_costo_hora            SMALLINT     CHECK (redondeo_costo_hora BETWEEN 2 AND 5),
  redondeo_costo_fila            SMALLINT     DEFAULT 2 CHECK (redondeo_costo_fila BETWEEN 2 AND 5),
  redondeo_subtotales            SMALLINT     CHECK (redondeo_subtotales BETWEEN 2 AND 5),
  redondeo_costo_directo         SMALLINT     CHECK (redondeo_costo_directo BETWEEN 2 AND 5),
  redondeo_costo_indirecto       SMALLINT     DEFAULT 2 CHECK (redondeo_costo_indirecto BETWEEN 2 AND 5),
  redondeo_precio_unitario       SMALLINT     NOT NULL DEFAULT 2 CHECK (redondeo_precio_unitario BETWEEN 2 AND 5),
  redondeo_renglon               SMALLINT     CHECK (redondeo_renglon BETWEEN 2 AND 5),
  -- Un 5 exacto al final: HALF_UP hacia arriba, HALF_EVEN al par.
  redondeo_empates               VARCHAR(9)   NOT NULL DEFAULT 'HALF_UP'
                                 CHECK (redondeo_empates IN ('HALF_UP', 'HALF_EVEN'))
);

-- =====================================================================================================
-- Insumos. Una base es CENTRAL (del sistema), PERSONAL (de un usuario) o PROYECTO (de un proyecto).
-- =====================================================================================================
CREATE TABLE base_insumos (
  id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  public_id   UUID         NOT NULL UNIQUE DEFAULT uuidv7(),
  nombre      VARCHAR(200) NOT NULL,
  tipo        VARCHAR(10)  NOT NULL CHECK (tipo IN ('CENTRAL', 'PERSONAL', 'PROYECTO')),
  usuario_id  BIGINT       REFERENCES usuario(id) ON DELETE CASCADE,
  proyecto_id BIGINT       REFERENCES proyecto(id) ON DELETE CASCADE,
  archivada   BOOLEAN      NOT NULL DEFAULT FALSE,
  created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
  CHECK ((tipo = 'CENTRAL' AND usuario_id IS NULL AND proyecto_id IS NULL)
      OR (tipo = 'PERSONAL' AND usuario_id IS NOT NULL AND proyecto_id IS NULL)
      OR (tipo = 'PROYECTO' AND usuario_id IS NULL AND proyecto_id IS NOT NULL))
);

CREATE TABLE insumo (
  id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  public_id       UUID          NOT NULL UNIQUE DEFAULT uuidv7(),
  base_id         BIGINT        NOT NULL REFERENCES base_insumos(id) ON DELETE CASCADE,
  codigo          VARCHAR(50)   NOT NULL,
  tipo            VARCHAR(12)   NOT NULL CHECK (tipo IN ('EQUIPO','MANO_OBRA','MATERIAL','TRANSPORTE')),
  descripcion     TEXT          NOT NULL,
  unidad          VARCHAR(10)   NOT NULL,
  precio_unitario NUMERIC(14,6) NOT NULL CHECK (precio_unitario > 0),
  created_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
  -- Cuándo se puso el precio. Corregir el texto no la cambia.
  updated_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
  -- En un proyecto, el insumo de una base CENTRAL del que se copió. Solo sirve para reconocerlo (plan 060).
  insumo_central_id BIGINT      REFERENCES insumo(id) ON DELETE SET NULL,
  UNIQUE (base_id, codigo),
  -- Equipo y mano de obra entran con su tarifa por hora ya calculada.
  CHECK (tipo NOT IN ('EQUIPO','MANO_OBRA') OR unidad = 'h')
);

-- Lista de referencia. Ninguna clave foránea apunta aquí y la aplicación no la consulta: la unidad de un insumo es libre.
CREATE TABLE unidad_catalogo (
  codigo      VARCHAR(10)  PRIMARY KEY,
  descripcion VARCHAR(100) NOT NULL
);

-- =====================================================================================================
-- Presupuesto, capítulos, APU y rubros
-- =====================================================================================================
CREATE TABLE presupuesto (
  id                   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  public_id            UUID          NOT NULL UNIQUE DEFAULT uuidv7(),
  proyecto_id          BIGINT        NOT NULL REFERENCES proyecto(id) ON DELETE CASCADE,
  version              SMALLINT      NOT NULL,
  es_vigente           BOOLEAN       NOT NULL DEFAULT FALSE,
  origen_id            BIGINT        REFERENCES presupuesto(id) ON DELETE SET NULL,
  notas                TEXT,
  porcentaje_indirecto NUMERIC(7,6)  CHECK (porcentaje_indirecto BETWEEN 0 AND 1.0000),
  total                NUMERIC(14,6) NOT NULL DEFAULT 0,
  created_at           TIMESTAMPTZ   NOT NULL DEFAULT now(),
  updated_at           TIMESTAMPTZ   NOT NULL DEFAULT now(),
  UNIQUE (proyecto_id, version)
);
-- Una sola versión vigente por proyecto.
CREATE UNIQUE INDEX ux_presupuesto_vigente ON presupuesto (proyecto_id) WHERE es_vigente;

CREATE TABLE capitulo (
  id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  presupuesto_id BIGINT        NOT NULL REFERENCES presupuesto(id) ON DELETE CASCADE,
  parent_id      BIGINT        REFERENCES capitulo(id) ON DELETE CASCADE,
  item           VARCHAR(20)   NOT NULL,
  descripcion    TEXT          NOT NULL,
  orden          SMALLINT      NOT NULL,
  total          NUMERIC(14,6) NOT NULL DEFAULT 0,
  public_id      UUID          NOT NULL UNIQUE DEFAULT uuidv7(),
  UNIQUE (presupuesto_id, item)
);

CREATE TABLE apu (
  id                           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  public_id                    UUID          NOT NULL UNIQUE DEFAULT uuidv7(),
  presupuesto_id               BIGINT        NOT NULL REFERENCES presupuesto(id) ON DELETE CASCADE,
  codigo                       VARCHAR(20)   NOT NULL,
  descripcion                  TEXT          NOT NULL,
  unidad                       VARCHAR(10)   NOT NULL,
  porcentaje_indirecto         NUMERIC(7,6),              -- NULL = el del proyecto
  porcentaje_descuento         NUMERIC(5,4)  NOT NULL DEFAULT 0,  -- sin uso: no hay descuento por APU
  especificacion_tecnica       TEXT,
  costo_directo                NUMERIC(14,6) NOT NULL DEFAULT 0,
  costo_indirecto              NUMERIC(14,6) NOT NULL DEFAULT 0,
  costo_total                  NUMERIC(14,6) NOT NULL DEFAULT 0,
  created_at                   TIMESTAMPTZ   NOT NULL DEFAULT now(),
  updated_at                   TIMESTAMPTZ   NOT NULL DEFAULT now(),
  porcentaje_herramienta_menor NUMERIC(7,6)               -- NULL = el del proyecto
                               CHECK (porcentaje_herramienta_menor BETWEEN 0 AND 1),
  -- Se guarda aparte del costo total: redondear el total guardado (6 decimales) redondearía dos veces.
  precio_unitario              NUMERIC(14,6) NOT NULL DEFAULT 0,
  UNIQUE (presupuesto_id, codigo)
);

CREATE TABLE apu_seccion (
  id       BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  apu_id   BIGINT        NOT NULL REFERENCES apu(id) ON DELETE CASCADE,
  tipo     VARCHAR(12)   NOT NULL CHECK (tipo IN ('EQUIPO','MANO_OBRA','MATERIAL','TRANSPORTE')),
  subtotal NUMERIC(14,6) NOT NULL DEFAULT 0,
  orden    SMALLINT      NOT NULL,
  UNIQUE (apu_id, tipo)
);

CREATE TABLE apu_detalle (
  id                     BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  public_id              UUID          NOT NULL UNIQUE DEFAULT uuidv7(),
  seccion_id             BIGINT        NOT NULL REFERENCES apu_seccion(id) ON DELETE CASCADE,
  -- NULL en la herramienta menor y en las filas de plantilla cuyo insumo no se encontró.
  insumo_id              BIGINT        REFERENCES insumo(id) ON DELETE RESTRICT,
  descripcion            TEXT          NOT NULL,
  orden                  SMALLINT      NOT NULL,
  es_herramienta_menor   BOOLEAN       NOT NULL DEFAULT FALSE,
  cantidad               NUMERIC(12,6) CHECK (cantidad > 0),
  -- Un precio 0 marca una fila pendiente: la plantilla no encontró su insumo.
  tarifa_jornal          NUMERIC(14,6) CHECK (tarifa_jornal IS NULL OR tarifa_jornal >= 0),
  costo_hora             NUMERIC(14,6) NOT NULL DEFAULT 0,
  rendimiento            NUMERIC(10,6) CHECK (rendimiento > 0),
  unidad                 VARCHAR(10),
  precio_unitario_tarifa NUMERIC(14,6) CHECK (precio_unitario_tarifa IS NULL OR precio_unitario_tarifa >= 0),
  costo                  NUMERIC(14,6) NOT NULL DEFAULT 0
);

CREATE TABLE rubro (
  id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  capitulo_id     BIGINT        NOT NULL REFERENCES capitulo(id) ON DELETE CASCADE,
  apu_id          BIGINT        NOT NULL UNIQUE REFERENCES apu(id) ON DELETE RESTRICT,  -- 1:1 (D-09)
  item            VARCHAR(20)   NOT NULL,
  codigo          VARCHAR(20)   NOT NULL,
  descripcion     TEXT          NOT NULL,
  unidad          VARCHAR(10)   NOT NULL,
  -- La API exige más de 0; el 0 es de los rubros que nacen de una plantilla, a la espera de su cantidad.
  cantidad        NUMERIC(12,6) NOT NULL CHECK (cantidad >= 0),
  precio_unitario NUMERIC(14,6) NOT NULL DEFAULT 0,
  precio_total    NUMERIC(14,6) NOT NULL DEFAULT 0,
  public_id       UUID          NOT NULL UNIQUE DEFAULT uuidv7()
);

CREATE TABLE plantilla_apu (
  id                     BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  public_id              UUID        NOT NULL UNIQUE DEFAULT uuidv7(),
  nombre                 TEXT        NOT NULL,
  tipo                   VARCHAR(10) NOT NULL CHECK (tipo IN ('SISTEMA','PERSONAL')),
  usuario_id             BIGINT      REFERENCES usuario(id) ON DELETE CASCADE,
  descripcion_rubro      TEXT,
  unidad                 VARCHAR(10),
  especificacion_tecnica TEXT,
  snapshot_secciones     JSONB       NOT NULL,
  created_at             TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at             TIMESTAMPTZ NOT NULL DEFAULT now(),
  -- El nombre pesa más que la descripción del rubro.
  busqueda_fts tsvector GENERATED ALWAYS AS (
    setweight(to_tsvector('public.spanish_unaccent'::regconfig, coalesce(nombre, '')), 'A') ||
    setweight(to_tsvector('public.spanish_unaccent'::regconfig, coalesce(descripcion_rubro, '')), 'B')
  ) STORED,
  CHECK ((tipo = 'SISTEMA' AND usuario_id IS NULL)
      OR (tipo = 'PERSONAL' AND usuario_id IS NOT NULL))
);

-- =====================================================================================================
-- Cronograma: uno por versión del presupuesto y una actividad por rubro
-- =====================================================================================================
CREATE TABLE cronograma (
  id                               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  presupuesto_id                   BIGINT        NOT NULL UNIQUE REFERENCES presupuesto(id) ON DELETE CASCADE,
  unidad_tiempo                    VARCHAR(10)   NOT NULL CHECK (unidad_tiempo IN ('SEMANA','MES')),
  numero_periodos                  SMALLINT      NOT NULL,
  total_general_revisado           NUMERIC(14,6),
  fecha_revision                   TIMESTAMPTZ,
  updated_at                       TIMESTAMPTZ   NOT NULL DEFAULT now(),
  public_id                        UUID          NOT NULL UNIQUE DEFAULT uuidv7(),
  -- SHA-256 del presupuesto al revisarlo; si ya no coincide, el cronograma está desactualizado.
  presupuesto_fingerprint_revisado CHAR(64),
  -- CHAR rellena con espacios, así que la expresión también rechaza los valores cortos.
  CONSTRAINT chk_cronograma_fingerprint
    CHECK (presupuesto_fingerprint_revisado IS NULL OR presupuesto_fingerprint_revisado ~ '^[0-9a-f]{64}$'),
  -- Diez años como máximo.
  CONSTRAINT chk_cronograma_periodos_unidad
    CHECK ((unidad_tiempo = 'SEMANA' AND numero_periodos BETWEEN 1 AND 520)
        OR (unidad_tiempo = 'MES' AND numero_periodos BETWEEN 1 AND 120))
);

CREATE TABLE actividad (
  id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  cronograma_id      BIGINT        NOT NULL REFERENCES cronograma(id) ON DELETE CASCADE,
  rubro_id           BIGINT        NOT NULL UNIQUE REFERENCES rubro(id) ON DELETE CASCADE,
  peso_ponderado     NUMERIC(11,8) NOT NULL DEFAULT 0,
  -- Puntos porcentuales del presupuesto por período, como texto decimal: {"1":"0.39690000"}.
  avance_por_periodo JSONB         NOT NULL DEFAULT '{}',
  public_id          UUID          NOT NULL UNIQUE DEFAULT uuidv7(),
  -- Reparto que fijó el usuario. Todo recálculo escala desde aquí, no desde el anterior, para no acumular
  -- restos del redondeo (plan 051). NULL = el avance actual es el de partida.
  avance_partida     JSONB,
  peso_partida       NUMERIC(11,8),
  CONSTRAINT chk_actividad_partida CHECK ((avance_partida IS NULL) = (peso_partida IS NULL))
);

-- =====================================================================================================
-- Tablas sin uso, reservadas en el diseño (descuento global y enlaces directos)
-- =====================================================================================================
CREATE TABLE descuento_global_snapshot (
  presupuesto_id      BIGINT PRIMARY KEY REFERENCES presupuesto(id) ON DELETE CASCADE,
  porcentaje_aplicado NUMERIC(5,4) NOT NULL,
  valores_originales  JSONB        NOT NULL,
  created_at          TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE presupuesto_descuento_global (
  presupuesto_id    BIGINT PRIMARY KEY REFERENCES presupuesto(id) ON DELETE CASCADE,
  porcentaje_actual NUMERIC(5,4) NOT NULL DEFAULT 0,
  updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE presupuesto_rubro (
  id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  presupuesto_id BIGINT      NOT NULL REFERENCES presupuesto(id) ON DELETE CASCADE,
  apu_id         BIGINT      NOT NULL REFERENCES apu(id) ON DELETE CASCADE,
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (presupuesto_id, apu_id)
);

CREATE TABLE cronograma_actividad (
  id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  presupuesto_id BIGINT      NOT NULL REFERENCES presupuesto(id) ON DELETE CASCADE,
  rubro_id       BIGINT      NOT NULL REFERENCES rubro(id) ON DELETE CASCADE,
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (presupuesto_id, rubro_id)
);

-- =====================================================================================================
-- Referencia y bitácora
-- =====================================================================================================
CREATE TABLE valor_referencia (
  clave       VARCHAR(50)  PRIMARY KEY,
  valor       VARCHAR(100) NOT NULL,
  descripcion TEXT         NOT NULL,
  fuente      VARCHAR(200) NOT NULL,
  updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- `evento` sale de un catálogo cerrado (D-13) y `detalle` nunca lleva datos personales.
CREATE TABLE log_actividad (
  id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  usuario_id        BIGINT      REFERENCES usuario(id) ON DELETE SET NULL,
  evento            VARCHAR(60) NOT NULL,
  entidad           VARCHAR(30),
  entidad_id        BIGINT,
  detalle           JSONB,
  created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
  public_id         UUID        NOT NULL DEFAULT uuidv7(),
  entidad_public_id UUID
);

-- =====================================================================================================
-- Exportación de documentos. Aquí solo va el control; los archivos están en el almacenamiento S3.
-- =====================================================================================================
CREATE TABLE documento_exportacion (
  id                    BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  operation_id          UUID         NOT NULL UNIQUE DEFAULT uuidv7(),
  usuario_id            BIGINT       REFERENCES usuario(id) ON DELETE SET NULL,
  idempotency_key       UUID         NOT NULL,
  presupuesto_id        BIGINT       REFERENCES presupuesto(id) ON DELETE SET NULL,
  presupuesto_public_id UUID         NOT NULL,
  documento             VARCHAR(28)  NOT NULL
                        CHECK (documento IN ('presupuesto', 'apus', 'especificaciones-tecnicas', 'cronograma')),
  request_sha256        CHAR(64)     NOT NULL CHECK (request_sha256 ~ '^[0-9a-f]{64}$'),
  revision_sha256       CHAR(64)     NOT NULL CHECK (revision_sha256 ~ '^[0-9a-f]{64}$'),
  estado                VARCHAR(10)  NOT NULL DEFAULT 'RESERVADA'
                        CHECK (estado IN ('RESERVADA', 'SUBIDA', 'AUDITADA')),
  -- `fence` sube cada vez que otra petición toma el relevo: la anterior ya no puede confirmar.
  fence                 BIGINT       NOT NULL DEFAULT 1 CHECK (fence > 0),
  lease_until           TIMESTAMPTZ  NOT NULL DEFAULT (now() + INTERVAL '2 minutes'),
  objeto_sha256         VARCHAR(44),
  objeto_bytes          BIGINT       CHECK (objeto_bytes > 0 AND objeto_bytes <= 67108864),  -- 64 MiB
  objeto_mime           VARCHAR(100),
  objeto_nombre         VARCHAR(128),
  uploaded_at           TIMESTAMPTZ,
  auditado_en           TIMESTAMPTZ,
  created_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
  cleanup_fence         BIGINT       NOT NULL DEFAULT 0 CHECK (cleanup_fence >= 0),
  cleanup_claim_until   TIMESTAMPTZ,
  deleted_at            TIMESTAMPTZ,
  UNIQUE (usuario_id, idempotency_key),
  -- Los datos del archivo están todos o ninguno, según se haya confirmado la subida.
  CHECK ((estado = 'RESERVADA' AND uploaded_at IS NULL AND objeto_sha256 IS NULL
          AND objeto_bytes IS NULL AND objeto_mime IS NULL AND objeto_nombre IS NULL)
      OR (estado IN ('SUBIDA', 'AUDITADA') AND uploaded_at IS NOT NULL AND objeto_sha256 IS NOT NULL
          AND objeto_bytes IS NOT NULL AND objeto_mime IS NOT NULL AND objeto_nombre IS NOT NULL)),
  CHECK (estado <> 'AUDITADA' OR auditado_en IS NOT NULL),
  CONSTRAINT ck_documento_cleanup_confirmed CHECK (deleted_at IS NULL OR uploaded_at IS NOT NULL)
);

-- Permiso de descarga de un solo uso. Se guarda su SHA-256, no el valor que recibe el usuario.
CREATE TABLE documento_descarga_ticket (
  id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  exportacion_id BIGINT      NOT NULL REFERENCES documento_exportacion(id) ON DELETE CASCADE,
  token_sha256   CHAR(64)    NOT NULL UNIQUE CHECK (token_sha256 ~ '^[0-9a-f]{64}$'),
  issued_at      TIMESTAMPTZ NOT NULL,
  expires_at     TIMESTAMPTZ NOT NULL CHECK (expires_at > issued_at),
  consumed_at    TIMESTAMPTZ
);

-- =====================================================================================================
-- Control interno
-- =====================================================================================================
-- Un contador por correo en minúsculas, exista o no la cuenta (plan 045). Se borra al entrar bien.
CREATE TABLE intento_inicio_sesion (
  email           VARCHAR(254) PRIMARY KEY,
  fallos          INTEGER      NOT NULL CHECK (fallos >= 0),
  ventana_inicio  TIMESTAMPTZ  NOT NULL,
  bloqueado_hasta TIMESTAMPTZ
);

-- Proyectos que la aplicación recalcula al arrancar. Los anota una migración que cambie el cálculo (plan 046).
CREATE TABLE recalculo_pendiente (
  proyecto_id BIGINT PRIMARY KEY REFERENCES proyecto(id) ON DELETE CASCADE
);

-- =====================================================================================================
-- Índices
-- =====================================================================================================
CREATE INDEX ix_proyecto_usuario           ON proyecto(usuario_id);
CREATE INDEX ix_presupuesto_proyecto       ON presupuesto(proyecto_id);
CREATE INDEX ix_capitulo_presupuesto       ON capitulo(presupuesto_id);
CREATE INDEX ix_capitulo_parent            ON capitulo(parent_id);
CREATE INDEX ix_rubro_capitulo             ON rubro(capitulo_id);
CREATE INDEX ix_apu_presupuesto            ON apu(presupuesto_id);
CREATE INDEX ix_apu_seccion_apu            ON apu_seccion(apu_id);
CREATE INDEX ix_apu_detalle_seccion        ON apu_detalle(seccion_id);
CREATE INDEX ix_apu_detalle_insumo         ON apu_detalle(insumo_id);
CREATE INDEX ix_insumo_base                ON insumo(base_id);
-- Sin él, borrar una base central recorrería toda la tabla por cada insumo.
CREATE INDEX ix_insumo_central             ON insumo(insumo_central_id) WHERE insumo_central_id IS NOT NULL;
CREATE INDEX ix_base_insumos_proyecto      ON base_insumos(proyecto_id);
CREATE INDEX ix_base_insumos_usuario       ON base_insumos(usuario_id);
CREATE INDEX ix_firmante_proyecto          ON firmante(proyecto_id);
CREATE INDEX ix_actividad_cronograma       ON actividad(cronograma_id);
CREATE INDEX ix_plantilla_usuario          ON plantilla_apu(usuario_id);
CREATE INDEX ix_plantilla_apu_busqueda_fts ON plantilla_apu USING GIN (busqueda_fts);
CREATE INDEX ix_plantilla_proyecto_usuario ON plantilla_proyecto(usuario_id);
CREATE INDEX ix_log_fecha                  ON log_actividad(created_at DESC);
CREATE INDEX ix_log_usuario                ON log_actividad(usuario_id);
CREATE UNIQUE INDEX ux_log_actividad_public_id ON log_actividad(public_id);
CREATE INDEX ix_refresh_usuario            ON refresh_token(usuario_id);
CREATE INDEX ix_token_usuario              ON token_usuario(usuario_id);
CREATE INDEX idx_documento_exportacion_lease    ON documento_exportacion (estado, lease_until);
CREATE INDEX idx_documento_exportacion_uploaded ON documento_exportacion (uploaded_at) WHERE uploaded_at IS NOT NULL;
CREATE INDEX idx_documento_exportacion_cleanup  ON documento_exportacion (uploaded_at, id)
  WHERE uploaded_at IS NOT NULL AND deleted_at IS NULL;
CREATE INDEX idx_documento_descarga_ticket_expiry ON documento_descarga_ticket(expires_at);

-- =====================================================================================================
-- El identificador público no cambia nunca: está en enlaces, documentos y en la bitácora
-- =====================================================================================================
CREATE FUNCTION fn_assert_public_id_immutable()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
  IF NEW.public_id IS DISTINCT FROM OLD.public_id THEN
    RAISE EXCEPTION 'public_id is immutable' USING ERRCODE = 'P0001';
  END IF;
  RETURN NEW;
END;
$$;

DO $$
DECLARE
  _tabla TEXT;
BEGIN
  FOREACH _tabla IN ARRAY ARRAY['usuario', 'plantilla_proyecto', 'proyecto', 'firmante', 'base_insumos', 'insumo',
      'presupuesto', 'capitulo', 'apu', 'apu_detalle', 'rubro', 'plantilla_apu', 'cronograma', 'actividad'] LOOP
    EXECUTE format('CREATE TRIGGER trg_public_id_immutable BEFORE UPDATE OF public_id ON %I '
      'FOR EACH ROW EXECUTE FUNCTION fn_assert_public_id_immutable()', _tabla);
  END LOOP;
END
$$;

CREATE TRIGGER trg_log_actividad_public_id_immutable
  BEFORE UPDATE OF public_id ON log_actividad
  FOR EACH ROW EXECUTE FUNCTION fn_assert_public_id_immutable();

-- =====================================================================================================
-- Un insumo solo se enlaza con el de una base CENTRAL. Va aquí y no en un servicio porque el enlace también lo
-- escriben las semillas, que son SQL; un CHECK no puede mirar otra tabla (plan 060)
-- =====================================================================================================
CREATE FUNCTION fn_assert_insumo_central()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM insumo i JOIN base_insumos b ON b.id = i.base_id
      WHERE i.id = NEW.insumo_central_id AND b.tipo = 'CENTRAL') THEN
    RAISE EXCEPTION 'insumo_central_id debe ser un insumo de una base CENTRAL' USING ERRCODE = 'check_violation';
  END IF;
  RETURN NEW;
END;
$$;

CREATE TRIGGER trg_insumo_central
  BEFORE INSERT OR UPDATE OF insumo_central_id ON insumo
  FOR EACH ROW WHEN (NEW.insumo_central_id IS NOT NULL) EXECUTE FUNCTION fn_assert_insumo_central();
