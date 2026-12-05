# ByPass: análisis del estado actual y plan de la base global

> Objetivo del producto: **una sola app para moverse por la Comunidad de Madrid**.
> 1. "Quiero ir de aquí a aquí": rutas recomendadas en tiempo real, combinando todos los modos.
> 2. Paneles de llegadas tipo Adif para cualquier parada: Cercanías, Metro, Metro Ligero, EMT e interurbanos ("estoy en mi parada, ¿cuánto le queda al 79?").
> 3. Más adelante, una capa social por línea ("en la L5 hay retrasos", avisos, chat).
>
> Este documento cubre los puntos 1 y 2, que son la base. El 3 se monta encima.

---

## 0. Estado de la implementación (diciembre 2026)

Las fases 0 a 3, la base de la fase 4 y el mapa están hechos en la rama `claude/mobility-app-madrid-analysis-qk6cyd`, sin conectar ninguna API de pago ni con clave.

### Hecho

| Fase | Qué se ha hecho |
|---|---|
| 0. Ordenar | Flyway (`V1` = esquema real del dump, `V2` = base multioperador). Borrados `schema.sql`, `EnrutamientoService`, `GtfsImportService`, `alternativa_ruta` y el Dockerfile duplicado. Dockerfile multi-stage con usuario sin privilegios. `docker-compose` con healthcheck. Arreglada la codificación rota de `intercambiador_enlace`. Script `scripts/importar-gtfs.sh` |
| 1. Datos de toda la Comunidad | `estacion` y `linea` con `operador`, `modo`, estación padre, grupo y nombre normalizado. IDs ampliados, que ya no se truncan en silencio. El importador sirve para cualquier operador (Renfe, Metro, ML, EMT, interurbanos) y avisa al resto del backend al terminar. Las paradas del mismo sitio se agrupan solas (Sol = Cercanías + Metro). `/buscar`, `/paradas/cercanas`, `/paradas/{id}`, `/lineas` |
| 2. Panel de llegadas | Horario en memoria por día de servicio (con frecuencias y servicios pasada la medianoche). Retrasos y cancelaciones de Renfe GTFS-RT por tren y parada. Panel tipo Adif con la fuente de cada dato. Respaldo automático cuando un GTFS ha caducado. Interfaz `FuenteLlegadas`, lista para enchufar EMT o CRTM en vivo. `/avisos`, `/estado` |
| 3. Planificador | RAPTOR propio en memoria: transbordos andando, acceso y egreso a pie desde coordenadas, tiempo real y modo ByPass (penaliza las líneas con retrasos, evita las cortadas y compara con la ruta sin avisos). Etiquetas RECOMENDADA, BYPASS, MAS_RAPIDA y MENOS_TRANSBORDOS. `/viajes`. `/rutas/buscar` y `/rutas/estado-habituales` ya lo usan |
| 4. Comunidad (base) | **Chat por línea** con actualizaciones en vivo (SSE): un chat por familia de línea, mensajes que caducan a las 6 h, límites de envío, filtro de enlaces y teléfonos, denuncias y moderadores, nivel de confianza del autor y avisos de la línea en la misma pantalla. **Favoritos**: paradas con sus llegadas y rutas guardadas con su estado ByPass (OK, avisos, retrasos o alterada con alternativa). Migración `V3` |
| 4b. Mapa, datos y salud | **Trazado real** de las líneas (`shapes.txt`, `V4`) en `/viajes` y `/lineas/{id}`. `/paradas/en-zona` para el mapa. **Web de pruebas** mobile-first con mapa vectorial (MapLibre + OpenFreeMap) en `/`. **Avisos automáticos desde el chat** (varios viajeros en pocos minutos = posible incidencia). **Historial de retrasos** de Cercanías (`V5`) y `/lineas/{id}/puntualidad` ("suele ir con X min"). `/estado/salud`, `HEALTHCHECK` en Docker y CI en GitHub Actions |

### Decisiones tomadas (y por qué)

- **RAPTOR propio en vez de OTP, de momento.** Con los datos actuales responde sin esperas apreciables, no necesita otro servidor ni el mapa OSM, y aplica directamente las incidencias de la comunidad. Si más adelante hace falta el andar por calles reales o bicis, se puede poner OTP detrás del mismo `/viajes`.
- **Sin PostGIS, de momento.** Las búsquedas de cercanía usan una rejilla en memoria, que basta para todas las paradas de la Comunidad.
- **Se mantienen las tablas `estacion` y `linea` y los IDs con prefijo** (`madrid_metro_…`), para no romper la app ni los datos existentes.
- **Seguridad sin tocar** mientras estemos en desarrollo (ver la checklist "Antes de publicar").

### Problemas de datos detectados

- El **GTFS de Metro del dump caducó el 27/05/2026**. El backend usa el último periodo válido del mismo día de la semana y lo indica en `/estado`, pero hay que reimportarlo.
- En el dump, **la L3 de Metro no tiene viajes**. Se arregla al reimportar.
- Los IDs de tren del **tiempo real de Renfe** (`1025D…`) pueden no coincidir con los del GTFS estático del dump (`1024S…`). Hasta reimportar el GTFS de Renfe, verás casi todo como `PROGRAMADO`.

### Lo que te toca a ti (parte externa)

1. **Reimportar los GTFS**: `./scripts/importar-gtfs.sh` con los ZIP del portal de datos abiertos del CRTM (Metro, ML, EMT, interurbanos). Si alguno pide registro, se solicita a `gtfs_crtm@madrid.org`.
2. **Claves de API, cuando quieras tiempo real de autobuses**: registro en EMT MobilityLabs. Con la clave, se añade una `FuenteLlegadas` y el panel y el planificador la usan sin más cambios.
3. **Seguridad antes de publicar**: la checklist del final de la sección 4.
4. **Notificaciones push** para las rutas guardadas: crear el proyecto de Firebase (FCM). El estado de cada ruta ya se calcula; falta mandarlo al móvil.
5. **Moderadores**: decidir quién lo es y darle el rol `MODERADOR` en la tabla `usuario`.
6. **El mapa de la app**: el código de la app móvil no está en este repo. Si lo añades a la sesión, se cambia su mapa por uno como el de la web de pruebas.

La hoja de ruta completa está en [`ROADMAP.md`](ROADMAP.md).

---

## 1. Qué hay ahora mismo en el repo

| Pieza | Estado | Comentario |
|---|---|---|
| Spring Boot + PostgreSQL + JWT | Funciona | Base técnica válida. Se mantiene. |
| GTFS estático Renfe Cercanías (núcleo Madrid) | Importado | ~95 paradas, líneas C1…C10. |
| GTFS estático Metro de Madrid (CRTM) | Importado | ~272 paradas, L1–L12 y R. Usa `frequencies.txt`. |
| GTFS estático EMT, interurbanos y Metro Ligero | **No existe** | Faltan los modos que más usa la gente en superficie. |
| Tiempo real Renfe (GTFS-RT) | Parcial | Se lee `trip_updates`, pero se guarda **el retraso máximo por línea** y no por tren. |
| Tiempo real EMT, Metro e interurbanos | **No existe** | |
| Planificador A→B | Prototipo | Solo trayecto directo o **1 transbordo** en una tabla de intercambiadores escrita a mano. No calcula a pie desde una dirección. |
| Incidencias y votos de la comunidad | Base hecha | Buena semilla para la fase social. |

### 1.1 Problemas concretos encontrados

**Datos y tiempos que salen mal**
- `ProximasSalidasService` **ignora `gtfs_frequency`**. El GTFS de Metro define los servicios por frecuencias (p. ej. "cada 630 s de 01:00 a 02:00"), así que los minutos que se muestran para Metro salen de los viajes plantilla y no son correctos.
- El retraso en vivo se aplica **por línea**: si un tren de la C4 va 12 min tarde, *todas* las salidas de la C4 aparecen 12 min tarde. Hay que casar `trip_id` y `stop_time_update` del feed con cada salida.
- `GtfsRtSyncService` marca un tren como `DETENIDO` solo porque lleva ≥15 min de retraso, y genera filas de ocupación de vagones sin datos reales detrás.
- `PlanificadorService.buscarTramosDirectos` elige el viaje con **menor duración del día** (`DISTINCT ON codigo_corto`), no el próximo que sale. La hora de llegada se calcula como "ahora + duración".
- Los IDs se truncan con `limitar(…, 32)`. Al añadir EMT o interurbanos con prefijo pueden **colisionar sin avisar**.

**Rendimiento**
- `/catalogo/cercanas` hace `findAll()` de todas las estaciones y, **por cada una**, consulta sus líneas y sus próximas salidas. Solo después filtra por radio. Con las ~25.000 paradas de la Comunidad sería inviable.
- El planificador con transbordo recorre todos los intercambiadores y lanza varias consultas por cada uno (N+1).

**Mantenimiento**
- Hay **dos planificadores** (`EnrutamientoService` con Dijkstra sobre `linea_estacion` y `PlanificadorService` sobre GTFS) y **dos importadores** (`GtfsImportService` y `GtfsStaticImporterService`).
- `database/schema.sql` **no coincide con la BD real**: le faltan las tablas `gtfs_*` y lleva pegado un error de PowerShell al final. Con `ddl-auto=validate`, levantar el proyecto desde cero no funciona sin el dump.
- El README habla de MySQL y Java 21. El proyecto usa PostgreSQL y Java 25.
- Hay un `Dockerfile` y un `.dockerignore` dentro de `src/main/java/...`.

**Seguridad (se deja así mientras estamos en desarrollo; ver "Antes de publicar" en la sección 4)**
- `SecurityConfig` lee `app.swagger.enabled` con valor por defecto `true`, y esa propiedad no está definida. Resultado: **`/api/v1/admin/**` (importar GTFS) es público por defecto**.
- `app.jwt.secret` tiene un secreto por defecto en `application.properties`. Si no se define `JWT_SECRET`, cualquiera puede firmar tokens.
- `bypass.dump` está en git con usuarios, emails y hashes de refresh tokens. Hay que sacarlo del repo y servir los datos con un script de importación.

---

## 2. Fuentes de datos por modo (Comunidad de Madrid)

| Modo | Horarios (estático) | Tiempo real | Notas |
|---|---|---|---|
| **Cercanías** | GTFS Renfe / CRTM | **GTFS-RT Renfe oficial** (`trip_updates`, `vehicle_positions`, `alerts`) | La mejor fuente. Da minutos reales y retrasos por tren, como Adif. |
| **Metro** | GTFS CRTM (frecuencias) | Sin API pública oficial conocida | Mostrar "cada X min" o "≈ N min" a partir de las frecuencias y marcarlo como **aproximado**. |
| **Metro Ligero** | GTFS CRTM | Igual que Metro | |
| **EMT** | GTFS EMT / CRTM | **API EMT MobilityLabs** (llegadas por parada; requiere registro gratuito) | Es lo de "la parada X, ¿cuánto le queda a la línea Y?". |
| **Interurbanos** | GTFS CRTM | El CRTM publica posiciones en tiempo real a Google Maps (abril de 2026). **Falta confirmar si hay un feed abierto para terceros.** | Si no lo hay, horario teórico marcado como "programado". Merece la pena escribir al CRTM (contacto `gtfs_crtm@madrid.org`). |
| Urbanos de otros municipios | GTFS CRTM | Igual que interurbanos | |

**Regla de oro:** cada tiempo que se muestra lleva su **fuente** (`TIEMPO_REAL`, `PROGRAMADO` o `FRECUENCIA`). Es lo que da confianza al usuario.

**Evitar** depender de endpoints no oficiales (los de las webs de Adif o Metro): se rompen sin aviso y pueden incumplir sus condiciones de uso. Si se usan alguna vez, que sea detrás de un adaptador que se pueda apagar.

---

## 3. La base global propuesta

```
            App (Android/iOS/Web)
                     │
        ┌────────────▼────────────┐
        │   ByPass API (Spring)   │  ← autenticación, comunidad, ranking "ByPass", caché
        └──┬──────────┬────────┬──┘
           │          │        │
   ┌───────▼───┐ ┌────▼─────┐ ┌▼──────────────────────┐
   │ Postgres  │ │   OTP2   │ │ Adaptadores tiempo real│
   │ + PostGIS │ │ (rutas)  │ │ Renfe · EMT · CRTM ... │
   └───────────┘ └──────────┘ └────────────────────────┘
        ▲            ▲
        └── GTFS CRTM (todos los modos) + OSM Madrid ── import nocturno
```

### 3.1 Modelo de datos único multioperador (GTFS-like)
- Tablas: `agencia`, `parada` (con `parent_station`: estación ≠ andén ≠ poste), `linea`, `viaje`, `horario_parada`, `frecuencia`, `calendario`, `recorrido` (shapes para dibujar la línea en el mapa).
- **IDs sin truncar** (`VARCHAR(64)` o más), con el operador como columna y no como prefijo.
- **`codigo_publico`** en cada parada: el número que el usuario ve en el poste (EMT, CRTM). Permite buscar "parada 1234" directamente.
- **PostGIS** con índice espacial: las paradas cercanas pasan a ser una sola consulta `ST_DWithin`.
- **Flyway** para las migraciones: `schema.sql` deja de existir como fichero suelto y la BD se puede levantar desde cero.

### 3.2 Servicio de llegadas unificado (el "panel Adif" para todo)
Una interfaz y un adaptador por operador:

```java
interface ProveedorLlegadas {
    boolean soporta(Parada p);
    List<Llegada> llegadas(Parada p, Instant ahora);
}
record Llegada(String linea, String color, String destino, int minutos,
               LocalTime hora, Fuente fuente, Integer retrasoMin, String anden) {}
enum Fuente { TIEMPO_REAL, PROGRAMADO, FRECUENCIA }
```

- `RenfeGtfsRtProveedor`: casa `trip_id` con `stop_time_update` para tener el retraso **por tren y parada**.
- `EmtMobilityLabsProveedor`: llamada bajo demanda por parada, con caché de 20–30 s (la API tiene límites de uso).
- `GtfsProgramadoProveedor`: respaldo para cualquier parada; **sí** tiene en cuenta `frequencies` (Metro).
- El servicio combina los resultados (el tiempo real tiene prioridad sobre el programado del mismo viaje) y los ordena.

Endpoint único: `GET /api/v1/paradas/{id}/llegadas?linea=79` → sirve igual para un andén de Cercanías, una estación de Metro o un poste de la EMT.

### 3.3 Planificador "de aquí a aquí": no reinventarlo
Planificar bien en Madrid exige caminar desde una dirección, multimodalidad real, varios transbordos, horarios del día, frecuencias y retrasos en vivo. Escribirlo a mano es meses de trabajo.

**Recomendación: [OpenTripPlanner 2](https://www.opentripplanner.org/) en un contenedor aparte**, cargado con:
- todos los GTFS del CRTM, Renfe y EMT;
- el extracto OSM de la Comunidad de Madrid (para los tramos a pie y los accesos);
- el GTFS-RT de Renfe (OTP lo consume directamente).

Spring hace de **BFF**: llama a la API GraphQL de OTP, recibe 3–5 itinerarios y aplica la capa propia de ByPass:
- penaliza las líneas con incidencias confirmadas por la comunidad;
- marca la opción "ByPass" cuando evita un problema;
- traduce cada tramo al formato de la app.

Con esto sobran `EnrutamientoService`, `PlanificadorService`, `alternativa_ruta` e `intercambiador_enlace` (las alternativas escritas a mano).

### 3.4 API mínima para la app

| Endpoint | Para qué |
|---|---|
| `GET /buscar?q=` | Autocompletar paradas, líneas y direcciones. |
| `GET /paradas/cercanas?lat&lon&radio` | Mapa y "qué tengo cerca", con próximas llegadas. |
| `GET /paradas/{id}/llegadas` | Panel de llegadas en tiempo real. |
| `GET /lineas/{id}` | Recorrido, paradas, color y avisos activos. |
| `GET /lineas/{id}/vehiculos` | Trenes y buses en el mapa (donde haya posiciones). |
| `GET /viajes?desde=lat,lon&hasta=lat,lon&hora=` | Rutas A→B (OTP + capa ByPass). |
| `GET /avisos` | Alertas oficiales y de la comunidad, filtrables por línea. |

---

## 4. Orden de trabajo recomendado

> ✅ Fases 0 a 3 hechas y base de la fase 4 hecha (ver sección 0). Lo que sigue en esta lista es el plan original, como referencia.

**Fase 0: ordenar (1 semana)**
1. Flyway con el esquema real y borrar el `schema.sql` roto.
2. Script que descargue e importe los GTFS, para poder levantar la BD desde cero sin depender del dump.
3. Unificar importadores; borrar `EnrutamientoService` y su grafo escrito a mano.
4. Mover el `Dockerfile` a su sitio y poner Postgres + PostGIS en `docker-compose`.

> Mientras estemos en desarrollo **no se toca la seguridad**: las rutas de admin siguen abiertas, el secreto JWT conserva su valor por defecto y el dump sigue en el repo, para poder probar fácil.

**Fase 1: datos de toda la Comunidad (2–3 semanas)**
1. Modelo multioperador (3.1) e importación de **todos** los GTFS del CRTM.
2. Job nocturno que reimporta los GTFS cuando cambian.
3. `/paradas/cercanas` y `/buscar` con PostGIS y búsqueda por texto.

**Fase 2: panel de llegadas en tiempo real (2–3 semanas)**
1. `ProveedorLlegadas` con Renfe GTFS-RT (por tren), EMT MobilityLabs y el respaldo programado con frecuencias.
2. Caché en memoria (Caffeine) y, si hace falta, Redis.
3. Confirmar con el CRTM si hay feed abierto de interurbanos y, si lo hay, añadir su adaptador.

**Fase 3: planificador (2–3 semanas)**
1. OTP2 en `docker-compose` con los GTFS, el OSM y el GTFS-RT de Renfe.
2. BFF `/viajes` con la capa ByPass (incidencias y reordenación).

**Fase 4: comunidad por línea (después)**
- Partir de `reporte_incidencia`, `voto_reporte` y `trust_score`, que ya existen.
- Un canal por línea con WebSocket o SSE: mensajes cortos, caducidad automática, moderación y límites de envío.
- Los avisos con suficientes votos alimentan el ranking del planificador y los paneles ("⚠️ 14 viajeros reportan retrasos en la L5").

**Antes de publicar (obligatorio)**
- [ ] `/api/v1/admin/**` solo para el rol `ADMIN`; definir `app.swagger.enabled=false` en producción.
- [ ] `JWT_SECRET` obligatorio por variable de entorno, sin valor por defecto en `application.properties`.
- [ ] `COOKIE_SECURE=true` y CORS limitado al dominio real de la app.
- [ ] Sacar `bypass.dump` del repo **y de su historial** (tiene usuarios, emails y hashes) y rotar todo lo que contenga.
- [ ] Claves de terceros (EMT MobilityLabs, etc.) solo por variables de entorno, nunca en git.
- [ ] Límites de peticiones en las rutas públicas (llegadas, búsqueda, rutas).

---

## 5. Qué hace a ByPass distinto (para no ser otro Google Maps)
1. **Todo Madrid en un panel**: Cercanías, Metro, EMT e interurbanos con el mismo formato y la fuente siempre visible.
2. **Modo ByPass**: si tu ruta de siempre tiene problemas, te avisa *antes* de salir y te da la alternativa.
3. **La comunidad como sensor**: los reportes verificados mejoran las rutas de todos, sobre todo en Metro, donde no hay tiempo real oficial.
4. **Rutas guardadas** ("casa → trabajo") con aviso push cuando algo cambia (ya existe una base en `/rutas/estado-habituales`).
