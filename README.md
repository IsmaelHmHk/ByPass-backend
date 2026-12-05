# ByPass Backend

Backend de **ByPass**, la app para moverse por la Comunidad de Madrid con todos los transportes en un solo sitio:

- **"Quiero ir de aquí a aquí"**: rutas combinando Cercanías, Metro, Metro Ligero, EMT e interurbanos, con tiempo real cuando existe y con el **modo ByPass**, que esquiva las líneas con incidencias.
- **Paneles de llegadas tipo Adif** para cualquier parada: minutos que faltan, por línea y destino, indicando siempre si el dato es en vivo, programado o estimado por frecuencia.
- **Avisos por línea**: incidencias oficiales (GTFS-RT de Renfe) y reportes de la comunidad. Es la base del futuro chat por línea.

El análisis completo y el plan están en [`docs/ANALISIS_Y_PLAN_BASE.md`](docs/ANALISIS_Y_PLAN_BASE.md).

## Stack

- Java 25 y Spring Boot 4 (Web, Security, Data JPA, Validation)
- PostgreSQL 16 con migraciones **Flyway** (`src/main/resources/db/migration`)
- Caffeine para cachés en memoria
- GTFS estático y GTFS-Realtime (Protocol Buffers)
- Planificador **RAPTOR** propio que trabaja sobre un horario en memoria (sin servicios externos)

## Arrancar en local

```bash
# 1. Base de datos
docker compose up -d postgres

# 2. (Opcional) Cargar los datos de prueba del dump
pg_restore -h localhost -p 5434 -U bypass -d bypass_db --no-owner bypass.dump

# 3. Backend (Flyway crea o actualiza el esquema al arrancar)
SWAGGER_ENABLED=true ./mvnw spring-boot:run
```

También puedes levantar todo en contenedores con `docker compose --profile app up --build`.

Swagger queda en `http://localhost:8080/swagger-ui.html` y el estado de los datos en `GET /api/v1/estado`.

Variables útiles:

| Variable | Por defecto | Para qué |
|---|---|---|
| `DB_URL` / `DB_USER` / `DB_PASS` | `localhost:5434`, `bypass` | Conexión a Postgres |
| `GTFSRT_ENABLED` | `true` | Sincronización del tiempo real de Renfe |
| `SWAGGER_ENABLED` | `false` | Documentación interactiva |

## Datos

Los horarios salen de los GTFS oficiales. Para cargarlos o actualizarlos:

```bash
./scripts/importar-gtfs.sh
```

- **Renfe Cercanías**: se descarga solo (es público).
- **Metro, Metro Ligero, EMT, interurbanos y urbanos**: se publican en el portal de datos abiertos del Consorcio (CRTM). Descarga cada ZIP y pásalo al script:

  ```bash
  METRO_ZIP=~/Descargas/google_transit_M4.zip EMT_ZIP=~/Descargas/google_transit_M6.zip ./scripts/importar-gtfs.sh
  ```

Al terminar una importación, el backend reagrupa las paradas y recarga el horario sin reiniciarse.

## API pública (sin login)

| Método y ruta | Qué devuelve |
|---|---|
| `GET /api/v1/viajes?desde=40.41,-3.70&hasta=madrid_renfe_18101` | Itinerarios recomendados. `desde` y `hasta` admiten coordenadas `lat,lon` o un id de parada. Opcionales: `fecha`, `hora` (HH:mm), `soloAccesible`, `maxTransbordos` |
| `GET /api/v1/paradas/{id}/llegadas?linea=C4&agrupar=true` | Panel de llegadas. Con `agrupar`, incluye todo el intercambiador (en Sol salen Cercanías y Metro) |
| `GET /api/v1/paradas/cercanas?lat=..&lon=..&radio=800` | Paradas cercanas con sus líneas y próximas llegadas |
| `GET /api/v1/paradas/{id}` | Ficha de la parada: líneas, paradas del mismo sitio y transbordos |
| `GET /api/v1/buscar?q=gaspar` | Búsqueda de paradas (nombre o código de poste) y de líneas |
| `GET /api/v1/lineas?modo=METRO` | Líneas, opcionalmente filtradas por modo |
| `GET /api/v1/lineas/{id}` | Recorridos por sentido y avisos activos de la línea |
| `GET /api/v1/avisos?linea=C4` | Avisos activos, oficiales y de la comunidad |
| `GET /api/v1/estado` | Vigencia de cada GTFS y estado del tiempo real |

Cada llegada y cada tramo de un viaje indica su `fuente`:

- `TIEMPO_REAL`: horario corregido con el retraso que publica el operador.
- `PROGRAMADO`: horario oficial, sin datos en vivo.
- `FRECUENCIA`: el operador solo publica "cada X minutos", así que la hora es una estimación.

Siguen disponibles las rutas anteriores (`/auth`, `/incidencias`, `/trenes`, `/catalogo`, `/rutas`). `/rutas/buscar` y `/rutas/estado-habituales` usan ya el planificador nuevo.

## Administración

- `POST /api/v1/admin/gtfs/importar`: paradas y líneas de un GTFS (multipart: `file`, `prefijo`, `operador`, `filtroRoutePrefix`).
- `POST /api/v1/admin/gtfs/horarios`: horarios del mismo GTFS.

> ⚠️ Mientras estemos en desarrollo, las rutas de admin están abiertas y el secreto JWT tiene un valor por defecto. Antes de publicar hay que pasar la checklist de seguridad de `docs/ANALISIS_Y_PLAN_BASE.md`.

## Tests

```bash
./mvnw test
```

Incluyen el planificador RAPTOR con horarios inventados, la agrupación de paradas, los avisos, el panel de llegadas y la normalización de textos.
