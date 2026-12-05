-- =============================================================================
-- V3: comunidad por línea (chat) y favoritos del usuario
--
--  * mensaje_linea: mensajes cortos por línea ("en la L5 hay retrasos"). Caducan
--    solos; se ocultan si los denuncian varios usuarios o un moderador.
--  * denuncia_mensaje: un usuario solo puede denunciar un mensaje una vez.
--  * parada_favorita / ruta_guardada: "mis paradas" y "casa → trabajo".
-- =============================================================================

CREATE TABLE mensaje_linea (
    id_mensaje      BIGSERIAL PRIMARY KEY,
    -- Familia de la línea (OPERADOR|CODIGO, con C4a/C4b → C4): el chat es el mismo
    clave_linea     VARCHAR(80)  NOT NULL,
    id_linea        VARCHAR(64)  REFERENCES linea(id_linea) ON DELETE SET NULL,
    id_estacion     VARCHAR(64)  REFERENCES estacion(id_estacion) ON DELETE SET NULL,
    id_usuario      BIGINT       NOT NULL REFERENCES usuario(id_usuario) ON DELETE CASCADE,
    texto           VARCHAR(280) NOT NULL,
    creado_en       TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expira_en       TIMESTAMPTZ  NOT NULL,
    oculto          BOOLEAN      NOT NULL DEFAULT FALSE,
    motivo_oculto   VARCHAR(20),
    num_denuncias   INTEGER      NOT NULL DEFAULT 0
);

CREATE INDEX idx_mensaje_linea_clave ON mensaje_linea (clave_linea, id_mensaje DESC) WHERE oculto = FALSE;
CREATE INDEX idx_mensaje_linea_usuario ON mensaje_linea (id_usuario, creado_en DESC);

CREATE TABLE denuncia_mensaje (
    id_mensaje  BIGINT      NOT NULL REFERENCES mensaje_linea(id_mensaje) ON DELETE CASCADE,
    id_usuario  BIGINT      NOT NULL REFERENCES usuario(id_usuario) ON DELETE CASCADE,
    motivo      VARCHAR(20) NOT NULL,
    creado_en   TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id_mensaje, id_usuario)
);

CREATE TABLE parada_favorita (
    id_usuario  BIGINT      NOT NULL REFERENCES usuario(id_usuario) ON DELETE CASCADE,
    id_estacion VARCHAR(64) NOT NULL REFERENCES estacion(id_estacion) ON DELETE CASCADE,
    alias       VARCHAR(40),
    creado_en   TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id_usuario, id_estacion)
);

CREATE TABLE ruta_guardada (
    id_ruta         BIGSERIAL PRIMARY KEY,
    id_usuario      BIGINT      NOT NULL REFERENCES usuario(id_usuario) ON DELETE CASCADE,
    nombre          VARCHAR(60) NOT NULL,
    -- "lat,lon" o id de parada, igual que en /api/v1/viajes
    desde           VARCHAR(80) NOT NULL,
    hasta           VARCHAR(80) NOT NULL,
    hora_habitual   TIME,
    -- Días en que se usa: bit 0 = lunes ... bit 6 = domingo (127 = todos)
    dias            SMALLINT    NOT NULL DEFAULT 127,
    solo_accesible  BOOLEAN     NOT NULL DEFAULT FALSE,
    creado_en       TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_ruta_guardada_usuario ON ruta_guardada (id_usuario);
