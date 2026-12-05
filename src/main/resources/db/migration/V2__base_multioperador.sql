-- =============================================================================
-- V2 - Base multioperador
--  * IDs más largos: los GTFS de EMT, interurbanos y Metro Ligero tienen IDs
--    largos y antes se truncaban a 32 caracteres (riesgo de colisiones).
--  * Operador y modo en paradas y líneas (Cercanías, Metro, EMT...).
--  * Agrupación de paradas: "Sol" Cercanías + andenes de Metro = un mismo grupo.
--  * Nombre normalizado (sin tildes, minúsculas) para el buscador.
--  * Se elimina alternativa_ruta (alternativas escritas a mano, ya sin uso).
-- =============================================================================

-- 1. Ampliar identificadores ---------------------------------------------------
ALTER TABLE estacion               ALTER COLUMN id_estacion          TYPE VARCHAR(64);
ALTER TABLE estacion               ALTER COLUMN codigo_parada        TYPE VARCHAR(32);
ALTER TABLE estacion               ALTER COLUMN nombre               TYPE VARCHAR(160);
ALTER TABLE linea                  ALTER COLUMN id_linea             TYPE VARCHAR(64);
ALTER TABLE linea                  ALTER COLUMN codigo_corto         TYPE VARCHAR(32);
ALTER TABLE linea                  ALTER COLUMN nombre_largo         TYPE VARCHAR(200);
ALTER TABLE linea_estacion         ALTER COLUMN id_linea             TYPE VARCHAR(64);
ALTER TABLE linea_estacion         ALTER COLUMN id_estacion          TYPE VARCHAR(64);
ALTER TABLE gtfs_trip              ALTER COLUMN trip_id              TYPE VARCHAR(128);
ALTER TABLE gtfs_trip              ALTER COLUMN id_linea             TYPE VARCHAR(64);
ALTER TABLE gtfs_trip              ALTER COLUMN service_id           TYPE VARCHAR(128);
ALTER TABLE gtfs_trip              ALTER COLUMN headsign             TYPE VARCHAR(200);
ALTER TABLE gtfs_stop_time         ALTER COLUMN trip_id              TYPE VARCHAR(128);
ALTER TABLE gtfs_stop_time         ALTER COLUMN id_estacion          TYPE VARCHAR(64);
ALTER TABLE gtfs_frequency         ALTER COLUMN trip_id              TYPE VARCHAR(128);
ALTER TABLE gtfs_service_calendar  ALTER COLUMN service_id           TYPE VARCHAR(128);
ALTER TABLE gtfs_service_exception ALTER COLUMN service_id           TYPE VARCHAR(128);
ALTER TABLE intercambiador_enlace  ALTER COLUMN id_estacion_origen   TYPE VARCHAR(64);
ALTER TABLE intercambiador_enlace  ALTER COLUMN id_estacion_destino  TYPE VARCHAR(64);
ALTER TABLE tren                   ALTER COLUMN id_tren              TYPE VARCHAR(128);
ALTER TABLE tren                   ALTER COLUMN id_linea             TYPE VARCHAR(64);
ALTER TABLE tren                   ALTER COLUMN destino              TYPE VARCHAR(200);
ALTER TABLE ocupacion_vagon        ALTER COLUMN id_tren              TYPE VARCHAR(128);
ALTER TABLE reporte_incidencia     ALTER COLUMN id_linea             TYPE VARCHAR(64);
ALTER TABLE reporte_incidencia     ALTER COLUMN id_estacion          TYPE VARCHAR(64);
ALTER TABLE reporte_incidencia     ALTER COLUMN id_tren              TYPE VARCHAR(128);
ALTER TABLE log_analitica_operador ALTER COLUMN id_linea             TYPE VARCHAR(64);
ALTER TABLE log_analitica_operador ALTER COLUMN id_estacion          TYPE VARCHAR(64);

-- 2. Operador, modo y agrupación en paradas --------------------------------------
ALTER TABLE estacion ADD COLUMN IF NOT EXISTS operador           VARCHAR(50);
ALTER TABLE estacion ADD COLUMN IF NOT EXISTS modo               VARCHAR(20);
ALTER TABLE estacion ADD COLUMN IF NOT EXISTS id_estacion_padre  VARCHAR(64);
ALTER TABLE estacion ADD COLUMN IF NOT EXISTS grupo              VARCHAR(64);
ALTER TABLE estacion ADD COLUMN IF NOT EXISTS nombre_normalizado VARCHAR(160);

UPDATE estacion SET operador = 'RENFE_CERCANIAS', modo = 'CERCANIAS'
 WHERE operador IS NULL AND id_estacion LIKE 'madrid\_renfe\_%';
UPDATE estacion SET operador = 'METRO_MADRID', modo = 'METRO'
 WHERE operador IS NULL AND id_estacion LIKE 'madrid\_metro\_%';
UPDATE estacion SET operador = 'DESCONOCIDO', modo = 'OTRO' WHERE operador IS NULL;

ALTER TABLE estacion ALTER COLUMN operador SET NOT NULL;
ALTER TABLE estacion ALTER COLUMN modo     SET NOT NULL;

CREATE INDEX IF NOT EXISTS idx_estacion_grupo  ON estacion (grupo);
CREATE INDEX IF NOT EXISTS idx_estacion_nombre_norm ON estacion (nombre_normalizado);

-- 3. Modo y color de texto en líneas ----------------------------------------------
ALTER TABLE linea ADD COLUMN IF NOT EXISTS modo        VARCHAR(20);
ALTER TABLE linea ADD COLUMN IF NOT EXISTS color_texto VARCHAR(7);

UPDATE linea SET modo = CASE operador
        WHEN 'RENFE_CERCANIAS' THEN 'CERCANIAS'
        WHEN 'METRO_MADRID'    THEN 'METRO'
        WHEN 'METRO_LIGERO'    THEN 'METRO_LIGERO'
        WHEN 'EMT_MADRID'      THEN 'BUS_EMT'
        WHEN 'INTERURBANOS_CRTM' THEN 'BUS_INTERURBANO'
        ELSE 'OTRO' END
 WHERE modo IS NULL;
UPDATE linea SET color_texto = '#FFFFFF' WHERE color_texto IS NULL;

ALTER TABLE linea ALTER COLUMN modo SET NOT NULL;

-- 4. Índices que faltaban ---------------------------------------------------------
CREATE INDEX IF NOT EXISTS idx_gtfs_frequency_trip ON gtfs_frequency (trip_id);
CREATE INDEX IF NOT EXISTS idx_reporte_linea_expira ON reporte_incidencia (id_linea, expira_en);
CREATE INDEX IF NOT EXISTS idx_tren_linea ON tren (id_linea);

-- 5. Textos con la codificación rota (insertados desde PowerShell) ------------------
UPDATE intercambiador_enlace SET descripcion_paso =
    replace(replace(replace(replace(replace(replace(replace(descripcion_paso,
        'subterr?neo', 'subterráneo'),
        'Vest?bulo',   'Vestíbulo'),
        'vest?bulo',   'vestíbulo'),
        'Cercan?as',   'Cercanías'),
        'Pr?ncipe',    'Príncipe'),
        'L?nea',       'Línea'),
        'conexi?n',    'conexión')
 WHERE descripcion_paso LIKE '%?%';

-- 6. Usuario técnico que firma las alertas oficiales de GTFS-RT ---------------------
INSERT INTO usuario (nombre, email, password_hash, rol, trust_score)
SELECT 'Sistema GTFS-RT', 'sistema_gtfsrt@bypass.local', '!sin-login!', 'ADMIN', 5.00
WHERE NOT EXISTS (SELECT 1 FROM usuario WHERE email = 'sistema_gtfsrt@bypass.local');

-- 7. Tablas de la versión anterior que ya no se usan --------------------------------
DROP TABLE IF EXISTS alternativa_ruta;
