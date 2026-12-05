-- =============================================================================
-- V4: trazado de los recorridos (shapes.txt del GTFS) para pintarlos en el mapa.
-- Cada shape se guarda como una polilínea codificada (formato de Google, 5 decimales):
-- ocupa ~10 veces menos que un punto por fila.
-- Si un GTFS no trae shapes, el backend dibuja líneas rectas entre paradas.
-- =============================================================================

ALTER TABLE gtfs_trip ADD COLUMN IF NOT EXISTS shape_id VARCHAR(128);

CREATE TABLE IF NOT EXISTS gtfs_shape (
    shape_id    VARCHAR(128) PRIMARY KEY,
    puntos      TEXT         NOT NULL,
    num_puntos  INTEGER      NOT NULL
);
