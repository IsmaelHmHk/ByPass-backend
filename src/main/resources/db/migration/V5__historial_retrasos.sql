-- Historial de retrasos de los trenes con tiempo real (hoy, Cercanías).
-- Una fila por viaje y día con el peor y el último retraso visto, para poder decir
-- "a esta hora la C4 suele ir con ~4 min de retraso". Se borra pasados 60 días.
CREATE TABLE IF NOT EXISTS retraso_viaje (
    fecha             DATE        NOT NULL,
    trip_id           VARCHAR(128) NOT NULL,
    clave_linea       VARCHAR(80) NOT NULL,
    id_linea          VARCHAR(64),
    hora              SMALLINT    NOT NULL,
    retraso_max_seg   INTEGER     NOT NULL,
    retraso_ultimo_seg INTEGER    NOT NULL,
    cancelado         BOOLEAN     NOT NULL DEFAULT FALSE,
    visto_en          TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (fecha, trip_id)
);

CREATE INDEX IF NOT EXISTS idx_retraso_viaje_linea ON retraso_viaje (clave_linea, fecha);
