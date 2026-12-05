-- =============================================================================
-- V1 - Esquema base de ByPass (PostgreSQL 16)
-- Es el esquema EXACTO que tenía la base de datos antes de introducir Flyway
-- (extraído de bypass.dump). En una BD que ya existía, Flyway marca esta
-- versión como "baseline" y no la ejecuta; en una BD vacía, la crea entera.
-- =============================================================================

CREATE TABLE alternativa_ruta (
    id_alternativa bigint NOT NULL,
    id_estacion_origen character varying(32) NOT NULL,
    id_estacion_destino character varying(32) NOT NULL,
    modo_transporte character varying(20) NOT NULL,
    linea_alternativa character varying(50) NOT NULL,
    tiempo_estimado_min integer NOT NULL,
    instrucciones character varying(300) NOT NULL
);
CREATE SEQUENCE alternativa_ruta_id_alternativa_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;
ALTER SEQUENCE alternativa_ruta_id_alternativa_seq OWNED BY alternativa_ruta.id_alternativa;
CREATE TABLE estacion (
    id_estacion character varying(32) NOT NULL,
    nombre character varying(120) NOT NULL,
    latitud numeric(10,7) NOT NULL,
    longitud numeric(10,7) NOT NULL,
    nucleo character varying(50) DEFAULT 'MADRID'::character varying NOT NULL,
    tiene_enlace_metro boolean DEFAULT false NOT NULL,
    tiene_enlace_bus boolean DEFAULT false NOT NULL,
    codigo_parada character varying(20),
    accesible_pmr boolean DEFAULT true NOT NULL
);
CREATE TABLE gtfs_frequency (
    id integer NOT NULL,
    trip_id character varying(80) NOT NULL,
    start_seconds integer NOT NULL,
    end_seconds integer NOT NULL,
    headway_secs integer NOT NULL
);
CREATE SEQUENCE gtfs_frequency_id_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;
ALTER SEQUENCE gtfs_frequency_id_seq OWNED BY gtfs_frequency.id;
CREATE TABLE gtfs_service_calendar (
    service_id character varying(64) NOT NULL,
    lunes boolean DEFAULT false NOT NULL,
    martes boolean DEFAULT false NOT NULL,
    miercoles boolean DEFAULT false NOT NULL,
    jueves boolean DEFAULT false NOT NULL,
    viernes boolean DEFAULT false NOT NULL,
    sabado boolean DEFAULT false NOT NULL,
    domingo boolean DEFAULT false NOT NULL,
    start_date date NOT NULL,
    end_date date NOT NULL
);
CREATE TABLE gtfs_service_exception (
    service_id character varying(64) NOT NULL,
    fecha date NOT NULL,
    exception_type smallint NOT NULL
);
CREATE TABLE gtfs_stop_time (
    trip_id character varying(80) NOT NULL,
    id_estacion character varying(32) NOT NULL,
    stop_sequence integer NOT NULL,
    arrival_seconds integer NOT NULL,
    departure_seconds integer NOT NULL
);
CREATE TABLE gtfs_trip (
    trip_id character varying(80) NOT NULL,
    id_linea character varying(32) NOT NULL,
    service_id character varying(64) NOT NULL,
    headsign character varying(120),
    direction_id smallint DEFAULT 0
);
CREATE TABLE intercambiador_enlace (
    id_enlace integer NOT NULL,
    id_estacion_origen character varying(100) NOT NULL,
    id_estacion_destino character varying(100) NOT NULL,
    minutos_caminando integer NOT NULL,
    accesible_pmr boolean DEFAULT false NOT NULL,
    descripcion_paso character varying(255)
);
CREATE SEQUENCE intercambiador_enlace_id_enlace_seq
    AS integer
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;
ALTER SEQUENCE intercambiador_enlace_id_enlace_seq OWNED BY intercambiador_enlace.id_enlace;
CREATE TABLE linea (
    id_linea character varying(32) NOT NULL,
    codigo_corto character varying(20) NOT NULL,
    nombre_largo character varying(150) NOT NULL,
    operador character varying(50) DEFAULT 'RENFE_CERCANIAS'::character varying NOT NULL,
    color_hex character varying(7) DEFAULT '#E60000'::character varying NOT NULL
);
CREATE TABLE linea_estacion (
    id_linea character varying(32) NOT NULL,
    id_estacion character varying(32) NOT NULL,
    orden_parada integer NOT NULL,
    tiempo_siguiente_min integer
);
CREATE TABLE log_analitica_operador (
    id_log bigint NOT NULL,
    id_linea character varying(32) NOT NULL,
    id_estacion character varying(32),
    fecha_evento date NOT NULL,
    hora_punta boolean DEFAULT false NOT NULL,
    tipo_evento character varying(40) NOT NULL,
    duracion_min integer DEFAULT 0 NOT NULL,
    usuarios_afectados_est integer DEFAULT 0 NOT NULL
);
CREATE SEQUENCE log_analitica_operador_id_log_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;
ALTER SEQUENCE log_analitica_operador_id_log_seq OWNED BY log_analitica_operador.id_log;
CREATE TABLE ocupacion_vagon (
    id_ocupacion bigint NOT NULL,
    id_tren character varying(50) NOT NULL,
    numero_vagon integer NOT NULL,
    nivel_saturacion character varying(20) NOT NULL,
    score_ponderado numeric(5,2) DEFAULT 0.00 NOT NULL,
    actualizado_en timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT ocupacion_vagon_nivel_saturacion_check CHECK (((nivel_saturacion)::text = ANY (ARRAY[('SIN_DATOS'::character varying)::text, ('VACIO'::character varying)::text, ('MODERADO'::character varying)::text, ('LLENO'::character varying)::text, ('COLAPSADO'::character varying)::text]))),
    CONSTRAINT ocupacion_vagon_numero_vagon_check CHECK (((numero_vagon >= 1) AND (numero_vagon <= 12)))
);
CREATE SEQUENCE ocupacion_vagon_id_ocupacion_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;
ALTER SEQUENCE ocupacion_vagon_id_ocupacion_seq OWNED BY ocupacion_vagon.id_ocupacion;
CREATE TABLE refresh_token (
    id_token bigint NOT NULL,
    id_usuario bigint NOT NULL,
    token_hash character varying(64) NOT NULL,
    familia_token character varying(36) NOT NULL,
    expira_en timestamp with time zone NOT NULL,
    revocado boolean DEFAULT false NOT NULL,
    creado_en timestamp with time zone DEFAULT now() NOT NULL
);
CREATE SEQUENCE refresh_token_id_token_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;
ALTER SEQUENCE refresh_token_id_token_seq OWNED BY refresh_token.id_token;
CREATE TABLE reporte_incidencia (
    id_reporte bigint NOT NULL,
    id_usuario bigint NOT NULL,
    id_linea character varying(32),
    id_estacion character varying(32),
    id_tren character varying(50),
    tipo_incidencia character varying(30) NOT NULL,
    descripcion character varying(500),
    peso_confianza numeric(4,2) DEFAULT 1.00 NOT NULL,
    estado_verificacion character varying(20) DEFAULT 'PENDIENTE'::character varying NOT NULL,
    creado_en timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    expira_en timestamp with time zone NOT NULL,
    CONSTRAINT reporte_incidencia_estado_verificacion_check CHECK (((estado_verificacion)::text = ANY (ARRAY[('PENDIENTE'::character varying)::text, ('CONFIRMADO'::character varying)::text, ('DESCARTADO'::character varying)::text, ('RESUELTO'::character varying)::text]))),
    CONSTRAINT reporte_incidencia_tipo_incidencia_check CHECK (((tipo_incidencia)::text = ANY (ARRAY[('RETRASO'::character varying)::text, ('AVERIA_TREN'::character varying)::text, ('INFRAESTRUCTURA'::character varying)::text, ('AGLOMERACION'::character varying)::text, ('CORTE_VIA'::character varying)::text, ('OTRO'::character varying)::text])))
);
CREATE SEQUENCE reporte_incidencia_id_reporte_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;
ALTER SEQUENCE reporte_incidencia_id_reporte_seq OWNED BY reporte_incidencia.id_reporte;
CREATE TABLE tren (
    id_tren character varying(50) NOT NULL,
    id_linea character varying(32) NOT NULL,
    destino character varying(120) NOT NULL,
    num_vagones integer DEFAULT 6 NOT NULL,
    estado character varying(20) DEFAULT 'EN_HORA'::character varying NOT NULL,
    minutos_retraso integer DEFAULT 0 NOT NULL,
    ultima_actualizacion timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT tren_estado_check CHECK (((estado)::text = ANY (ARRAY[('EN_HORA'::character varying)::text, ('RETRASADO'::character varying)::text, ('SUPRIMIDO'::character varying)::text, ('DETENIDO'::character varying)::text])))
);
CREATE TABLE usuario (
    id_usuario bigint NOT NULL,
    nombre character varying(80) NOT NULL,
    email character varying(120) NOT NULL,
    password_hash character varying(255) NOT NULL,
    rol character varying(20) DEFAULT 'VIAJERO'::character varying NOT NULL,
    trust_score numeric(4,2) DEFAULT 1.00 NOT NULL,
    total_reportes integer DEFAULT 0 NOT NULL,
    reportes_validados integer DEFAULT 0 NOT NULL,
    activo boolean DEFAULT true NOT NULL,
    fecha_registro timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT usuario_rol_check CHECK (((rol)::text = ANY (ARRAY[('VIAJERO'::character varying)::text, ('MODERADOR'::character varying)::text, ('ADMIN'::character varying)::text]))),
    CONSTRAINT usuario_trust_score_check CHECK (((trust_score >= 0.00) AND (trust_score <= 5.00)))
);
CREATE SEQUENCE usuario_id_usuario_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;
ALTER SEQUENCE usuario_id_usuario_seq OWNED BY usuario.id_usuario;
CREATE TABLE voto_reporte (
    id_voto bigint NOT NULL,
    id_reporte bigint NOT NULL,
    id_usuario bigint NOT NULL,
    es_veridico boolean NOT NULL,
    votado_en timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL
);
CREATE SEQUENCE voto_reporte_id_voto_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;
ALTER SEQUENCE voto_reporte_id_voto_seq OWNED BY voto_reporte.id_voto;
ALTER TABLE ONLY alternativa_ruta ALTER COLUMN id_alternativa SET DEFAULT nextval('alternativa_ruta_id_alternativa_seq'::regclass);
ALTER TABLE ONLY gtfs_frequency ALTER COLUMN id SET DEFAULT nextval('gtfs_frequency_id_seq'::regclass);
ALTER TABLE ONLY intercambiador_enlace ALTER COLUMN id_enlace SET DEFAULT nextval('intercambiador_enlace_id_enlace_seq'::regclass);
ALTER TABLE ONLY log_analitica_operador ALTER COLUMN id_log SET DEFAULT nextval('log_analitica_operador_id_log_seq'::regclass);
ALTER TABLE ONLY ocupacion_vagon ALTER COLUMN id_ocupacion SET DEFAULT nextval('ocupacion_vagon_id_ocupacion_seq'::regclass);
ALTER TABLE ONLY refresh_token ALTER COLUMN id_token SET DEFAULT nextval('refresh_token_id_token_seq'::regclass);
ALTER TABLE ONLY reporte_incidencia ALTER COLUMN id_reporte SET DEFAULT nextval('reporte_incidencia_id_reporte_seq'::regclass);
ALTER TABLE ONLY usuario ALTER COLUMN id_usuario SET DEFAULT nextval('usuario_id_usuario_seq'::regclass);
ALTER TABLE ONLY voto_reporte ALTER COLUMN id_voto SET DEFAULT nextval('voto_reporte_id_voto_seq'::regclass);
ALTER TABLE ONLY alternativa_ruta
    ADD CONSTRAINT alternativa_ruta_pkey PRIMARY KEY (id_alternativa);
ALTER TABLE ONLY estacion
    ADD CONSTRAINT estacion_pkey PRIMARY KEY (id_estacion);
ALTER TABLE ONLY gtfs_frequency
    ADD CONSTRAINT gtfs_frequency_pkey PRIMARY KEY (id);
ALTER TABLE ONLY gtfs_service_calendar
    ADD CONSTRAINT gtfs_service_calendar_pkey PRIMARY KEY (service_id);
ALTER TABLE ONLY gtfs_service_exception
    ADD CONSTRAINT gtfs_service_exception_pkey PRIMARY KEY (service_id, fecha);
ALTER TABLE ONLY gtfs_stop_time
    ADD CONSTRAINT gtfs_stop_time_pkey PRIMARY KEY (trip_id, stop_sequence);
ALTER TABLE ONLY gtfs_trip
    ADD CONSTRAINT gtfs_trip_pkey PRIMARY KEY (trip_id);
ALTER TABLE ONLY intercambiador_enlace
    ADD CONSTRAINT intercambiador_enlace_pkey PRIMARY KEY (id_enlace);
ALTER TABLE ONLY linea_estacion
    ADD CONSTRAINT linea_estacion_pkey PRIMARY KEY (id_linea, id_estacion);
ALTER TABLE ONLY linea
    ADD CONSTRAINT linea_pkey PRIMARY KEY (id_linea);
ALTER TABLE ONLY log_analitica_operador
    ADD CONSTRAINT log_analitica_operador_pkey PRIMARY KEY (id_log);
ALTER TABLE ONLY ocupacion_vagon
    ADD CONSTRAINT ocupacion_vagon_id_tren_numero_vagon_key UNIQUE (id_tren, numero_vagon);
ALTER TABLE ONLY ocupacion_vagon
    ADD CONSTRAINT ocupacion_vagon_pkey PRIMARY KEY (id_ocupacion);
ALTER TABLE ONLY refresh_token
    ADD CONSTRAINT refresh_token_pkey PRIMARY KEY (id_token);
ALTER TABLE ONLY refresh_token
    ADD CONSTRAINT refresh_token_token_hash_key UNIQUE (token_hash);
ALTER TABLE ONLY reporte_incidencia
    ADD CONSTRAINT reporte_incidencia_pkey PRIMARY KEY (id_reporte);
ALTER TABLE ONLY tren
    ADD CONSTRAINT tren_pkey PRIMARY KEY (id_tren);
ALTER TABLE ONLY usuario
    ADD CONSTRAINT usuario_email_key UNIQUE (email);
ALTER TABLE ONLY usuario
    ADD CONSTRAINT usuario_pkey PRIMARY KEY (id_usuario);
ALTER TABLE ONLY voto_reporte
    ADD CONSTRAINT voto_reporte_id_reporte_id_usuario_key UNIQUE (id_reporte, id_usuario);
ALTER TABLE ONLY voto_reporte
    ADD CONSTRAINT voto_reporte_pkey PRIMARY KEY (id_voto);
CREATE INDEX idx_estacion_coords ON estacion USING btree (latitud, longitud);
CREATE INDEX idx_estacion_nombre ON estacion USING btree (nombre);
CREATE INDEX idx_gtfs_stop_time_estacion_salida ON gtfs_stop_time USING btree (id_estacion, departure_seconds);
CREATE INDEX idx_gtfs_trip_service ON gtfs_trip USING btree (service_id, id_linea);
CREATE INDEX idx_refresh_token_usuario ON refresh_token USING btree (id_usuario);
ALTER TABLE ONLY alternativa_ruta
    ADD CONSTRAINT alternativa_ruta_id_estacion_destino_fkey FOREIGN KEY (id_estacion_destino) REFERENCES estacion(id_estacion);
ALTER TABLE ONLY alternativa_ruta
    ADD CONSTRAINT alternativa_ruta_id_estacion_origen_fkey FOREIGN KEY (id_estacion_origen) REFERENCES estacion(id_estacion);
ALTER TABLE ONLY gtfs_frequency
    ADD CONSTRAINT gtfs_frequency_trip_id_fkey FOREIGN KEY (trip_id) REFERENCES gtfs_trip(trip_id) ON DELETE CASCADE;
ALTER TABLE ONLY gtfs_stop_time
    ADD CONSTRAINT gtfs_stop_time_id_estacion_fkey FOREIGN KEY (id_estacion) REFERENCES estacion(id_estacion) ON DELETE CASCADE;
ALTER TABLE ONLY gtfs_stop_time
    ADD CONSTRAINT gtfs_stop_time_trip_id_fkey FOREIGN KEY (trip_id) REFERENCES gtfs_trip(trip_id) ON DELETE CASCADE;
ALTER TABLE ONLY gtfs_trip
    ADD CONSTRAINT gtfs_trip_id_linea_fkey FOREIGN KEY (id_linea) REFERENCES linea(id_linea) ON DELETE CASCADE;
ALTER TABLE ONLY intercambiador_enlace
    ADD CONSTRAINT intercambiador_enlace_id_estacion_destino_fkey FOREIGN KEY (id_estacion_destino) REFERENCES estacion(id_estacion);
ALTER TABLE ONLY intercambiador_enlace
    ADD CONSTRAINT intercambiador_enlace_id_estacion_origen_fkey FOREIGN KEY (id_estacion_origen) REFERENCES estacion(id_estacion);
ALTER TABLE ONLY linea_estacion
    ADD CONSTRAINT linea_estacion_id_estacion_fkey FOREIGN KEY (id_estacion) REFERENCES estacion(id_estacion) ON DELETE CASCADE;
ALTER TABLE ONLY linea_estacion
    ADD CONSTRAINT linea_estacion_id_linea_fkey FOREIGN KEY (id_linea) REFERENCES linea(id_linea) ON DELETE CASCADE;
ALTER TABLE ONLY log_analitica_operador
    ADD CONSTRAINT log_analitica_operador_id_estacion_fkey FOREIGN KEY (id_estacion) REFERENCES estacion(id_estacion);
ALTER TABLE ONLY log_analitica_operador
    ADD CONSTRAINT log_analitica_operador_id_linea_fkey FOREIGN KEY (id_linea) REFERENCES linea(id_linea);
ALTER TABLE ONLY ocupacion_vagon
    ADD CONSTRAINT ocupacion_vagon_id_tren_fkey FOREIGN KEY (id_tren) REFERENCES tren(id_tren) ON DELETE CASCADE;
ALTER TABLE ONLY refresh_token
    ADD CONSTRAINT refresh_token_id_usuario_fkey FOREIGN KEY (id_usuario) REFERENCES usuario(id_usuario) ON DELETE CASCADE;
ALTER TABLE ONLY reporte_incidencia
    ADD CONSTRAINT reporte_incidencia_id_estacion_fkey FOREIGN KEY (id_estacion) REFERENCES estacion(id_estacion);
ALTER TABLE ONLY reporte_incidencia
    ADD CONSTRAINT reporte_incidencia_id_linea_fkey FOREIGN KEY (id_linea) REFERENCES linea(id_linea);
ALTER TABLE ONLY reporte_incidencia
    ADD CONSTRAINT reporte_incidencia_id_tren_fkey FOREIGN KEY (id_tren) REFERENCES tren(id_tren);
ALTER TABLE ONLY reporte_incidencia
    ADD CONSTRAINT reporte_incidencia_id_usuario_fkey FOREIGN KEY (id_usuario) REFERENCES usuario(id_usuario);
ALTER TABLE ONLY tren
    ADD CONSTRAINT tren_id_linea_fkey FOREIGN KEY (id_linea) REFERENCES linea(id_linea);
ALTER TABLE ONLY voto_reporte
    ADD CONSTRAINT voto_reporte_id_reporte_fkey FOREIGN KEY (id_reporte) REFERENCES reporte_incidencia(id_reporte) ON DELETE CASCADE;
ALTER TABLE ONLY voto_reporte
    ADD CONSTRAINT voto_reporte_id_usuario_fkey FOREIGN KEY (id_usuario) REFERENCES usuario(id_usuario) ON DELETE CASCADE;
