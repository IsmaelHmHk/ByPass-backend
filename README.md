# ByPass Backend

Backend de **ByPass**, la app para moverse por la Comunidad de Madrid con todos los transportes en un solo sitio.

| Qué quiere el usuario | Qué le da ByPass | Ruta |
|---|---|---|
| "Quiero ir de aquí a aquí" | Rutas que combinan Cercanías, Metro, Metro Ligero, EMT e interurbanos, con tiempo real y **modo ByPass** (esquiva las líneas con problemas) | `GET /api/v1/viajes` |
| "¿Cuánto le queda a mi tren o bus?" | Panel de llegadas **tipo Adif** para cualquier parada, con los minutos por línea y destino | `GET /api/v1/paradas/{id}/llegadas` |
| "¿Qué pasa en la C4 o en la L5?" | Avisos oficiales y de la comunidad por línea | `GET /api/v1/avisos` |
| "¿Qué hay cerca?" / "Busca Gaspar" | Paradas cercanas y buscador de paradas y líneas | `/paradas/cercanas`, `/buscar` |
| "Ojo, la L5 va fatal" | **Chat por línea** en vivo, con moderación por denuncias | `/lineas/{id}/chat` |
| "¿Cómo va mi ruta de casa al curro?" | **Favoritos**: mis paradas con sus llegadas y mis rutas con su estado (y la alternativa si hay incidencia) | `/favoritos/...` |
| "¿Esta línea suele ir mal a esta hora?" | **Puntualidad histórica**: "a esta hora suele ir con unos 5 min de retraso" | `GET /api/v1/lineas/{id}/puntualidad` |
| "¿Dónde está mi tren ahora?" | **Trenes y metros en circulación** con su posición (horario + retraso en vivo), destino y próximas paradas, para verlos moverse en el mapa | `GET /api/v1/vehiculos?zona=oeste,sur,este,norte` |

Y para verlo todo sin la app: una **web de pruebas** con mapa en `http://localhost:8080/` (ver [Web de pruebas](#web-de-pruebas)).

El análisis y el plan completos están en [`docs/ANALISIS_Y_PLAN_BASE.md`](docs/ANALISIS_Y_PLAN_BASE.md).

---

## Estado actual

**Funciona**
- Paneles de llegadas, buscador, paradas cercanas, fichas de parada y de línea, para todo operador cuyo GTFS esté importado.
- Planificador de rutas con transbordos a pie, tiempo real de Renfe y modo ByPass.
- Tiempo real de **Renfe Cercanías**: retrasos y cancelaciones por tren y parada, y avisos oficiales.
- Reportes de incidencias de la comunidad, con votos, que afectan a paneles y rutas.
- Chat por línea con actualizaciones en vivo (SSE), límites de envío, filtro de enlaces y teléfonos, y moderación por denuncias.
- Paradas favoritas y rutas guardadas, con su estado al momento (OK, avisos, retrasos o alterada con alternativa ByPass).
- Cuentas de usuario (anónima, registro y login) con JWT, y el termómetro de ocupación de vagones.
- **Avisos automáticos desde el chat**: si varios viajeros escriben en el chat de una línea en pocos minutos, sale un aviso "posible incidencia" (sin confirmar) en paneles, líneas y planificador.
- **Historial de retrasos** de Cercanías y estadística de puntualidad por línea y franja horaria.
- **Trazado real** de las líneas (shapes del GTFS) en los recorridos y en cada tramo de los itinerarios, para pintarlos en el mapa.
- **Web de pruebas mobile-first** con mapa vectorial, servida por el propio backend.
- Comprobación de salud (`/estado/salud`) y CI en GitHub Actions.

**Todavía no**
- Tiempo real de **interurbanos**: no hay API pública. Mientras tanto se muestra el horario programado (ver [Tiempo real](#tiempo-real)).
- **EMT** funciona en cuanto se ponen sus credenciales de MobilityLabs (ver [Tiempo real](#tiempo-real)); sin ellas no se descarga nada de EMT.
- Metro no publica tiempo real abierto: sus horas son estimaciones por frecuencia.
- Notificaciones push cuando una ruta guardada se altera (falta conectar Firebase o similar; el estado ya se calcula).
- Endurecer la seguridad antes de publicar (ver [Seguridad](#seguridad)).

**Datos del dump (`bypass.dump`)**: incluye Renfe Cercanías y Metro de Madrid. El GTFS de Metro **caducó el 27/05/2026** y no tiene viajes de la L3; el de Renfe es anterior al tiempo real actual. Hay que reimportarlos (ver [Datos](#datos)).

---

## Stack

- **Java 25** y **Spring Boot 4** (Web, Security, Data JPA, Validation, Scheduling)
- **PostgreSQL 16**, con el esquema gestionado por **Flyway**
- **Caffeine** para cachés en memoria
- **GTFS** (horarios oficiales) y **GTFS-Realtime** (Protocol Buffers)
- Planificador **RAPTOR** propio, sin servicios externos
- Swagger / OpenAPI con springdoc (opcional)

---

## Arrancar en local

Requisitos: Docker y JDK 25 (o solo Docker).

```bash
# 1. Base de datos (Postgres en el puerto 5434)
docker compose up -d postgres

# 2. (Opcional) Datos de prueba: Renfe + Metro
pg_restore -h localhost -p 5434 -U bypass -d bypass_db --no-owner bypass.dump

# 3. Backend en http://localhost:8080 (y la web de pruebas en la misma dirección)
SWAGGER_ENABLED=true ./mvnw spring-boot:run
```

Todo en contenedores: `docker compose --profile app up --build`.

Al arrancar:
1. Flyway crea el esquema o lo actualiza. Con una BD restaurada del dump, aplica solo la `V2`.
2. Las paradas del mismo sitio se agrupan, si aún no lo estaban.
3. El horario de hoy se carga en memoria, en segundo plano.
4. Si `GTFSRT_ENABLED=true`, empieza a leer el tiempo real de Renfe.

Comprobaciones rápidas:

```bash
curl localhost:8080/api/v1/estado                    # vigencia de cada GTFS y tiempo real
curl localhost:8080/api/v1/estado/salud              # UP / DEGRADADO / DOWN y qué falla
curl "localhost:8080/api/v1/buscar?q=sol"
curl "localhost:8080/api/v1/paradas/madrid_renfe_18101/llegadas"
curl "localhost:8080/api/v1/viajes?desde=40.2420,-3.7680&hasta=40.4350,-3.7190"   # Parla → Moncloa
```

Swagger: `http://localhost:8080/swagger-ui.html` (con `SWAGGER_ENABLED=true`).

---

## Web de pruebas

En `http://localhost:8080/` hay una web **pensada para el móvil** (en escritorio el panel pasa a la izquierda) para probar todo sin la app:

- **Mapa vectorial** (MapLibre GL) con fondo claro de [OpenFreeMap](https://openfreemap.org), gratis y sin clave. Si no carga, usa las teselas de OpenStreetMap.
- Buscador de paradas y líneas; las **paradas aparecen en el mapa** al acercarte (zoom 13,5 o más), con el color de su modo.
- **Panel de llegadas** de cada parada, que se refresca cada 20 s, con estrella para guardarla.
- **Planificador** "de aquí a aquí": origen en tu ubicación, en una parada o tocando el mapa; itinerarios con etiquetas, "sal en X min", el **trazado dibujado** (a pie, discontinuo) y el paso a paso.
- **Línea**: recorrido en el mapa, avisos, puntualidad histórica y su **chat en vivo**.
- Inicio con tus favoritos y lo que tienes cerca.
- Sesión anónima automática (se abre sola al escribir en el chat o guardar algo).

Archivos en `src/main/resources/static/`: `index.html`, `web/` (JS en módulos, sin compilar) y `vendor/maplibre/` (copiada en el repo, sin CDN). La CSP solo deja salir a las teselas.

> No sustituye a la app: sirve para enseñar y probar el backend, y como referencia de cómo debería verse el mapa en la app.

---

## Datos

### Fuentes

| Operador | Prefijo de IDs | Horario (GTFS) | Tiempo real |
|---|---|---|---|
| Renfe Cercanías | `madrid_renfe_` | Público, se descarga solo | ✅ GTFS-RT público (`gtfsrt.renfe.com`) |
| Metro de Madrid | `madrid_metro_` | Portal de datos abiertos del CRTM | ❌ No existe abierto (se estima por frecuencia) |
| Metro Ligero | `madrid_ml_` | CRTM | ❌ |
| EMT Madrid | `madrid_emt_` / `EMT_<poste>` | CRTM o la API de EMT | ✅ EMT MobilityLabs (con clave) |
| Interurbanos | `madrid_interurbanos_` | CRTM | ⏳ API del CRTM (requiere acceso) |
| Urbanos de otros municipios | `madrid_urbanos_` | CRTM | ⏳ |

### Importar o actualizar

```bash
./scripts/importar-gtfs.sh                         # Renfe (se descarga solo)
METRO_ZIP=~/Descargas/metro.zip EMT_ZIP=~/Descargas/emt.zip ./scripts/importar-gtfs.sh
BYPASS_URL=http://otro-servidor:8080 ./scripts/importar-gtfs.sh
```

Para cada operador, el script llama a los dos endpoints de admin: primero paradas y líneas, después horarios. Al terminar, el backend reagrupa las paradas y recarga el horario **sin reiniciarse**. Los operadores sin `*_URL` ni `*_ZIP` se saltan.

Para saber si un GTFS ha caducado, consulta `GET /api/v1/estado`. Si ha caducado, el backend usa el último periodo válido del mismo día de la semana y lo indica ahí.

---

## Cómo funciona por dentro

### Red y agrupación de paradas (`horario/Red`, `paradas/AgrupacionParadasService`)
- Todas las paradas y líneas de todos los operadores se cargan en memoria, junto con una rejilla espacial para buscar "lo que hay cerca".
- Las paradas se **agrupan por sitio** si cumplen una de estas condiciones:
  - comparten estación padre en el GTFS;
  - tienen el mismo nombre base a menos de 350 m;
  - están unidas en `intercambiador_enlace`.

  Así, "Sol" reúne Cercanías y las líneas de Metro, y el panel las muestra juntas.
- Transbordos a pie: entre paradas a menos de 350 m (distancia × 1,3 de rodeo, a 1,2 m/s) y los enlaces de intercambiador.

### Horario del día (`horario/HorarioDia`, `horario/HorarioService`)
- Se construye un horario por **día de servicio**. Las horas van en segundos desde el inicio del día y pueden pasar de 24:00 (los trenes de madrugada).
- Los viajes por **frecuencia** (Metro: "cada X min") se expanden en viajes concretos.
- Los viajes se agrupan en **patrones**: misma secuencia de paradas y sin adelantamientos.
- Se calcula y se guarda en caché bajo demanda; al importar un GTFS se invalida.

### Panel de llegadas (`llegadas/LlegadasService`)
- Mira 45 min atrás (por si hay trenes retrasados) y 3 h hacia delante, en el día de servicio de ayer y en el de hoy.
- Aplica el retraso en vivo de cada tren en esa parada y marca los trenes suprimidos.
- Muestra como máximo 3 salidas por línea y destino, y guarda el resultado en caché 20 s.
- Cada llegada indica su **fuente**:
  - `TIEMPO_REAL`: horario corregido con el dato del operador.
  - `PROGRAMADO`: horario oficial.
  - `FRECUENCIA`: estimación a partir de "cada X min" (`cadaMin`).

### Planificador (`planificador/Raptor`, `planificador/ViajesService`)
- **RAPTOR** (Delling et al., 2012): cada ronda añade un vehículo más, así que salen solas la opción "llegar antes" y la de "menos transbordos".
- Origen y destino pueden ser coordenadas (andando hasta las paradas a menos de 900 m, o 2,25 km si no hay ninguna) o un id de parada.
- Busca la hora pedida y las dos salidas siguientes, y añade la opción "ir andando" si el trayecto es corto.
- **Modo ByPass**:
  1. Calcula la ruta sin tener en cuenta los avisos.
  2. Calcula otra penalizando las líneas con avisos: +5 min si hay retrasos, +20 min si es grave.
  3. Repite bloqueando las líneas con incidencia grave.
  4. Si la ruta "normal" pasa por una línea afectada y hay alternativa, la marca como `AFECTADA_INCIDENCIA` y destaca la `BYPASS`.
- Ordena por hora de llegada + 4 min por transbordo. Etiquetas posibles: `RECOMENDADA`, `BYPASS`, `MAS_RAPIDA`, `MENOS_TRANSBORDOS`, `AFECTADA_INCIDENCIA`.
- Cada itinerario indica su `fiabilidad`: ALTA, MEDIA o BAJA.

### Tiempo real
- `GtfsRtSyncService` lee el GTFS-RT de Renfe: posiciones y retrasos cada 30 s, avisos cada 60 s.
  - Los retrasos se guardan en memoria (`tiemporeal/EstadoTiempoReal`, caducan a los 10 min) y en la tabla `tren`.
  - Los avisos oficiales se guardan como reportes del usuario de sistema `sistema_gtfsrt@bypass.local`.
- **EMT (MobilityLabs)**: paquete `emt/`. Variables de entorno: `EMT_CLIENT_ID` + `EMT_PASS_KEY` (credenciales de una aplicación) o `EMT_EMAIL` + `EMT_PASSWORD` (cuenta). Con ellas:
  - se descargan todas las paradas de EMT a `estacion` (id `EMT_<código del poste>`) al arrancar y cada día, así salen en el mapa y en "Cerca";
  - el panel de cualquier parada de EMT enseña las llegadas en vivo (caché de 20 s por parada). El token se renueva solo.
- **Para añadir CRTM u otros**: implementa `llegadas/FuenteLlegadas` como un `@Component`. El panel la usa automáticamente en las paradas que soporte.

### Avisos (`avisos/AvisosService`)
- Junta los avisos oficiales y los reportes de la comunidad activos, en caché 30 s.
- Gravedad: `NORMAL` < `AVISO` < `RETRASOS` < `GRAVE`.
  - Un corte de vía, una avería o un problema de infraestructura es `GRAVE` si es oficial o está confirmado. Si no, es `RETRASOS`.
  - Un retraso es `RETRASOS` si está confirmado. Si no, es `AVISO`.
  - **Un reporte sin confirmar nunca bloquea una línea.**
- Los avisos de una línea afectan a todas sus variantes: un aviso en la C4 afecta a la C4a y a la C4b.
- **Avisos desde el chat** (`avisos/ActividadChat`): si **3 o más viajeros distintos** escriben en el chat de una línea en **15 min**, se genera un aviso `ACTIVIDAD_CHAT` con fuente `CHAT` e id negativo (no se vota). Por las palabras que usan se adivina el tema: tren parado o avería, retrasos, aglomeración o "posible incidencia". Es `AVISO`, y sube a `RETRASOS` si son 5 o más hablando de parones o retrasos. Nunca es `GRAVE` ni bloquea la línea. Desaparece solo cuando el chat se calma.

### Historial de retrasos y puntualidad (`historial/HistorialRetrasos`)
- En cada lectura del tiempo real de Renfe se guarda, por viaje y día, el **peor retraso** visto y el último (`retraso_viaje`). Se borra a los 60 días.
- `GET /lineas/{id}/puntualidad` calcula, para el **mismo tipo de día que hoy** (laborable, sábado o domingo) y las **últimas 4 semanas** (sin contar hoy), por cada hora: viajes, retraso medio, retraso **habitual** (mediana), % de trenes a su hora (menos de 3 min) y % con más de 5 min. Con menos de 6 viajes en una franja no da cifra.
- `resumen` es la frase para la app: "A esta hora suele ir con unos 5 min de retraso (57% de los trenes más de 5 min tarde)". También va dentro de `GET /lineas/{id}` (`puntualidad`, `null` si la línea no tiene tiempo real).

### Trazado de las líneas (`horario/GeometriaService`, `horario/Polilinea`)
- El importador lee `shapes.txt` y guarda cada trazado como **polilínea codificada** (formato de Google, precisión 1e-5) en `gtfs_shape`; cada viaje apunta al suyo (`gtfs_trip.shape_id`).
- Cada tramo en transporte de `/viajes` trae `geometria`: el trazado recortado entre la parada de subida y la de bajada. Si el GTFS no trae shapes (Renfe) o el recorte no cuadra, son rectas entre paradas. Los tramos a pie, una recta.
- `GET /lineas/{id}` trae la `geometria` de cada sentido.
- Puntos en orden `[lon, lat]`, como GeoJSON, listos para el mapa.

### Chat por línea (`comunidad/ChatLineaService`, `comunidad/ChatEnVivo`)
- Un chat por **familia de línea**: la C4, la C4a y la C4b comparten conversación.
- Los mensajes caducan a las **6 h**: el chat es para "lo que está pasando ahora". Una semana después se borran de la base de datos.
- Al abrir el chat de una línea se ven también sus **avisos activos**, cuántos mensajes ha habido en la última hora y cuánta gente lo tiene abierto.
- Tiempo real con **Server-Sent Events** (`/chat/en-vivo`): eventos `mensaje` (nuevo) y `oculto` (retirado), más un latido cada 25 s.
- Reglas:
  - entre 3 y 280 caracteres;
  - sin enlaces ni teléfonos;
  - los gritos en mayúsculas se pasan a minúsculas;
  - 10 s entre mensajes, 8 cada 10 min, y no se puede repetir el mismo texto en 30 min;
  - las cuentas con confianza muy baja (por reportes falsos) no pueden escribir.
- Moderación: un mensaje se retira con 3 denuncias de usuarios distintos, con la denuncia de un moderador, o si lo borra su autor.
- Cada mensaje muestra el **nivel del autor** según su historial de reportes: `OFICIAL`, `MODERADOR`, `MUY_FIABLE`, `FIABLE` o `VIAJERO`.

### Favoritos (`favoritos/FavoritosService`)
- **Mis paradas** (hasta 20, con alias como "Curro"): cada una con sus próximas llegadas y avisos.
- **Mis rutas** (hasta 10): origen y destino (coordenadas o parada), hora habitual y días de uso.
- `GET /favoritos/rutas/estado` calcula cada ruta con el planificador. Si la hora habitual cae en las próximas 3 h, se consulta para esa hora. Si no, para ahora.
  - `OK`: todo normal, y te dice a qué hora salir.
  - `AVISO` o `RETRASOS`: avisos en alguna línea, o un retraso en vivo de 5 min o más.
  - `ALTERADO`: incidencia grave. Si hay alternativa, viene en `recomendada` y la de siempre en `habitual`.
  - `SIN_SERVICIO` o `SIN_DATOS`: no hay servicio, o la ruta no se ha podido calcular.

---

## API

Todas las rutas cuelgan de `/api/v1`. Los errores devuelven JSON con `status` y `error`.

### Pública (sin cuenta)

| Método y ruta | Parámetros | Devuelve |
|---|---|---|
| `GET /viajes` | `desde`, `hasta` (`lat,lon` o id de parada); opcionales `fecha` (AAAA-MM-DD), `hora` (HH:mm), `soloAccesible`, `maxTransbordos` (0–4) | Itinerarios con sus tramos (a pie o en transporte), horas, fuente, retraso y estado de la línea |
| `GET /paradas/{id}/llegadas` | `linea` (p. ej. `C4`, `79`, `L5`), `agrupar` (por defecto `true`), `limite` (por defecto 15) | Panel con las próximas salidas y los avisos de esas líneas |
| `GET /paradas/cercanas` | `lat`, `lon`, `radio` (por defecto 800 m), `limite`, `llegadas` (por defecto `true`) | Sitios cercanos con distancia, minutos andando, líneas y próximas llegadas |
| `GET /paradas/{id}` | | Ficha: líneas, paradas del mismo sitio, transbordos y accesibilidad |
| `GET /buscar` | `q`, `limite` | Paradas (por nombre o código de poste) y líneas (por código o nombre) |
| `GET /lineas` | `modo` (`CERCANIAS`, `METRO`, `METRO_LIGERO`, `BUS_EMT`, `BUS_INTERURBANO`, `BUS_URBANO`) | Líneas comerciales |
| `GET /lineas/{id}` | | Recorrido por sentido (con `geometria`), avisos activos y puntualidad |
| `GET /lineas/{id}/puntualidad` | | Retraso habitual por franja horaria (ver arriba) |
| `GET /paradas/en-zona` | `minLat`, `minLon`, `maxLat`, `maxLon`, `limite` (por defecto 400, máx. 1500) | Paradas dentro del recuadro, una por sitio, para pintarlas en el mapa (recuadro máx. ~0,25° × 0,35°) |
| `GET /avisos` | `linea`, `operador` | Avisos activos |
| `GET /estado` | | Vigencia de cada GTFS y última sincronización del tiempo real |
| `GET /estado/salud` | | `UP`, `DEGRADADO` (GTFS caducado, tiempo real parado…) o `DOWN` (sin BD, responde 503), con la lista de problemas. Lo usa el `HEALTHCHECK` de Docker |

Ejemplo de una llegada:

```json
{
  "idParada": "madrid_renfe_18101", "parada": "Sol",
  "linea": "C4", "color": "#2C2A86", "modo": "CERCANIAS", "operador": "RENFE_CERCANIAS",
  "destino": "Parla", "minutos": 4, "hora": "08:27", "horaProgramada": "08:25",
  "retrasoMin": 2, "fuente": "TIEMPO_REAL", "estado": "EN_HORA",
  "cadaMin": null, "estadoLinea": "NORMAL"
}
```

### Cuentas e incidencias

| Método y ruta | Acceso | Qué hace |
|---|---|---|
| `POST /auth/anonimo` | Público | Sesión anónima |
| `POST /auth/register`, `POST /auth/login` | Público | Registro y login (JWT + cookie de refresco) |
| `POST /auth/refresh`, `POST /auth/logout` | Público | Renovar o cerrar sesión |
| `POST /incidencias` | Con sesión | Reportar: `RETRASO`, `AVERIA_TREN`, `INFRAESTRUCTURA`, `AGLOMERACION`, `CORTE_VIA`, `OTRO` |
| `POST /incidencias/{id}/votar` | Con sesión | Confirmar o desmentir un reporte (`esVeridico`) |
| `GET /incidencias/linea/{idLinea}` | Público | Reportes de una línea |
| `GET /trenes/{idTren}/vagones` | Público | Termómetro de ocupación por vagón |
| `POST /trenes/{idTren}/vagones/reportar` | Con sesión | Reportar la ocupación de un vagón |
| `GET /trenes/linea/{idLinea}` | Con sesión | Trenes activos de una línea |

### Chat por línea

| Método y ruta | Acceso | Qué hace |
|---|---|---|
| `GET /lineas/{idLinea}/chat?antesDe=&limite=30` | Público | Mensajes recientes (los más nuevos primero; `antesDe` = id para cargar más), avisos de la línea y actividad |
| `GET /lineas/{idLinea}/chat/en-vivo` | Público | Server-Sent Events: `mensaje`, `oculto` |
| `POST /lineas/{idLinea}/chat` | Con sesión | Escribir: `{"texto": "...", "idParada": "opcional"}` |
| `POST /chat/mensajes/{id}/denunciar` | Con sesión | `{"motivo": "SPAM" \| "OFENSIVO" \| "FALSO" \| "DATOS_PERSONALES" \| "OTRO"}` |
| `DELETE /chat/mensajes/{id}` | Con sesión | Borrar el propio (o cualquiera, si eres moderador) |

### Favoritos (con sesión; vale la anónima)

| Método y ruta | Qué hace |
|---|---|
| `GET /favoritos/paradas?llegadas=true` | Mis paradas con sus próximas llegadas |
| `PUT /favoritos/paradas/{idParada}` | Guardar (cuerpo opcional `{"alias": "Curro"}`) |
| `DELETE /favoritos/paradas/{idParada}` | Quitar |
| `GET /favoritos/rutas` | Mis rutas |
| `POST /favoritos/rutas` | `{"nombre": "Casa → Curro", "desde": "40.236,-3.768", "hasta": "madrid_renfe_18101", "horaHabitual": "07:30", "dias": ["LUN","MAR","MIE","JUE","VIE"], "soloAccesible": false}` |
| `PUT /favoritos/rutas/{id}`, `DELETE /favoritos/rutas/{id}` | Cambiar o borrar |
| `GET /favoritos/rutas/estado` | Estado de todas mis rutas ahora mismo |

### Compatibilidad (primeras versiones de la app)

| Método y ruta | Notas |
|---|---|
| `GET /catalogo/lineas`, `/catalogo/lineas/{id}/estaciones`, `/catalogo/estaciones`, `/catalogo/estaciones/{id}/detalle`, `/catalogo/cercanas` | Catálogo antiguo; `/cercanas` ya usa el servicio nuevo |
| `GET /rutas/buscar?origen=&destino=&soloPmr=` | Usa el planificador nuevo |
| `POST /rutas/estado-habituales` | Estado de las rutas guardadas del usuario (`OK` / `ALTERADO`), con el planificador nuevo |

### Administración

| Método y ruta | Parámetros (multipart) |
|---|---|
| `POST /admin/gtfs/importar` | `file` (ZIP), `prefijo`, `operador`, `nucleo`, `filtroRoutePrefix` (Renfe: `10` = Madrid) |
| `POST /admin/gtfs/horarios` | `file`, `prefijo`, `filtroRoutePrefix` |

Las rutas de admin están **abiertas cuando `SWAGGER_ENABLED=true`** (modo desarrollo). Si no, piden sesión.

---

## Base de datos

Migraciones en `src/main/resources/db/migration`:
- `V1__esquema_base.sql`: el esquema original del dump.
- `V2__base_multioperador.sql`:
  - añade `operador`, `modo`, estación padre, `grupo` y `nombre_normalizado` a `estacion`, y `modo` y `color_texto` a `linea`;
  - amplía los IDs;
  - arregla los acentos rotos de `intercambiador_enlace`;
  - añade índices;
  - borra `alternativa_ruta`.
- `V3__comunidad_y_favoritos.sql`: chat por línea, denuncias, paradas favoritas y rutas guardadas.
- `V4__geometria_recorridos.sql`: `gtfs_shape` y `gtfs_trip.shape_id`.
- `V5__historial_retrasos.sql`: `retraso_viaje`.

| Tabla | Contenido |
|---|---|
| `estacion` | Paradas y estaciones de todos los operadores |
| `linea`, `linea_estacion` | Líneas y sus paradas |
| `intercambiador_enlace` | Pasillos entre estaciones (minutos, accesibilidad) |
| `gtfs_trip`, `gtfs_stop_time`, `gtfs_frequency` | Horarios |
| `gtfs_service_calendar`, `gtfs_service_exception` | Qué días circula cada servicio |
| `tren` | Último estado en vivo de cada tren de Renfe |
| `reporte_incidencia`, `voto_reporte` | Avisos oficiales y de la comunidad, con votos |
| `ocupacion_vagon` | Termómetro de vagones |
| `usuario`, `refresh_token` | Cuentas y sesiones |
| `log_analitica_operador` | Analítica para operadores |
| `mensaje_linea`, `denuncia_mensaje` | Chat por línea y sus denuncias |
| `parada_favorita`, `ruta_guardada` | Favoritos de cada usuario |
| `gtfs_shape` | Trazados de las líneas (polilínea codificada) |
| `retraso_viaje` | Historial de retrasos por viaje y día |

---

## Estructura del código

```
src/main/java/com/bypass/backend/
├── controller/     Endpoints REST
├── horario/        Red en memoria, horario por día y su carga desde la BD
├── paradas/        Agrupación de paradas, búsqueda, cercanas y líneas
├── llegadas/       Panel de llegadas y la interfaz FuenteLlegadas
├── comunidad/      Chat por línea: mensajes, filtro, denuncias y conexiones en vivo
├── favoritos/      Paradas favoritas y rutas guardadas con su estado
├── planificador/   RAPTOR y el servicio /viajes con el modo ByPass
├── avisos/         Avisos oficiales, de la comunidad y los automáticos del chat
├── historial/      Historial de retrasos y puntualidad por franja
├── tiemporeal/     Estado en vivo de los trenes
├── service/        Importador GTFS, GTFS-RT de Renfe, auth, incidencias y adaptadores antiguos
├── security/       JWT y límite de intentos de login
├── entity/, repository/, dto/   JPA y DTOs de las rutas antiguas
├── config/         Seguridad, CORS y cabeceras
├── exception/      Gestión de errores
└── util/           Modos de transporte y utilidades de texto y distancia
src/main/resources/static/  Web de pruebas (index.html, web/, vendor/maplibre/)
scripts/importar-gtfs.sh   Descarga e importación de GTFS
docs/                      Análisis, plan y hoja de ruta
.github/workflows/ci.yml   CI: compila y pasa los tests con un Postgres de servicio
```

---

## Configuración

| Variable / propiedad | Por defecto | Para qué |
|---|---|---|
| `DB_URL`, `DB_USER`, `DB_PASS` | `jdbc:postgresql://localhost:5434/bypass_db`, `bypass`, `bypass` | Base de datos |
| `PORT` | `8080` | Puerto HTTP |
| `GTFSRT_ENABLED` | `true` | Tiempo real de Renfe |
| `SWAGGER_ENABLED` | `false` | Swagger y rutas de admin abiertas |
| `JWT_SECRET` | valor de desarrollo | Firma de los tokens |
| `COOKIE_SECURE` | `false` | Cookie de refresco solo por HTTPS |
| `app.llegadas.cache-segundos` | `20` | Caché del panel |
| `app.planificador.radio-transbordo-m` | `350` | Distancia máxima de un transbordo a pie |
| `app.planificador.radio-acceso-m` | `900` | Paradas candidatas desde una coordenada |
| `app.planificador.max-transbordos` | `3` | Transbordos por defecto |
| `app.planificador.velocidad-pie`, `factor-rodeo` | `1.2` m/s, `1.3` | Cálculo de tiempos andando |
| `app.chat.horas-vida` | `6` | Horas que se ve un mensaje |
| `app.chat.segundos-entre-mensajes`, `max-por-10-min` | `10`, `8` | Límites de envío |
| `app.chat.denuncias-para-ocultar` | `3` | Denuncias para retirar un mensaje |
| `CHAT_USUARIOS_AVISO` (`app.chat.usuarios-para-aviso`) | `3` | Viajeros distintos en el chat para generar un aviso (0 = apagado) |
| `app.chat.minutos-para-aviso` | `15` | Ventana de tiempo para contarlos |

---

## Tests

```bash
./mvnw test
```

| Test | Qué comprueba |
|---|---|
| `RaptorTest` | Viaje directo, transbordo más rápido, línea bloqueada, retraso que hace perder el enlace y tren cancelado, con horarios inventados |
| `AgrupacionParadasServiceTest` | Agrupación por estación padre, nombre y enlaces |
| `LlegadasServiceTest` | Panel agrupado por sitio, retraso por tren, trenes suprimidos y servicios pasada la medianoche |
| `AvisosServiceTest` | Gravedad y familias de línea (C4 → C4a/C4b) |
| `TextoTest` | Normalización de nombres y distancias |
| `FiltroMensajesTest` | Enlaces, teléfonos, longitud, gritos y nivel del autor en el chat |
| `FavoritosServiceTest` | Estado de una ruta guardada (OK, avisos, retrasos, alterada con y sin alternativa), hora de consulta y días |
| `PolilineaTest` | Codificar y decodificar polilíneas (ejemplo oficial de Google) y recortar un trazado entre dos paradas |
| `ActividadChatTest` | Aviso automático del chat: mínimo de viajeros, temas (parado, retrasos, aglomeración), tildes y gravedad |
| `HistorialRetrasosTest` | Retraso habitual (mediana), % puntuales, cancelados aparte y tipo de día |
| `BackendApplicationTests` | Que la aplicación arranca y las migraciones se aplican (necesita Postgres en el 5434) |

44 tests. En GitHub se pasan solos en cada push (`.github/workflows/ci.yml`).

---

## Seguridad

Mientras estemos en desarrollo **se deja así a propósito**, para probar fácil: admin abierto con Swagger, `JWT_SECRET` por defecto y el dump en el repo.

Antes de publicar, hay que pasar la checklist de `docs/ANALISIS_Y_PLAN_BASE.md` (sección 4, "Antes de publicar"):
- admin solo para `ADMIN`;
- secreto JWT obligatorio;
- `COOKIE_SECURE=true` y CORS limitado al dominio de la app;
- sacar `bypass.dump` del historial;
- límite de peticiones en las rutas públicas.

---
## Estado actual de infraestructura y datos (Diciembre 2026)

* **Migración de infraestructura completada:**
  * **Frontend:** Desplegado en Vercel (`bypass-frontend.vercel.app`), conectado directamente al nuevo backend en Oracle Cloud.
  * **Backend y Base de Datos:** Migrados desde Render y Neon a una instancia propia en **Oracle Cloud Infrastructure (OCI)** (`bypass-backend`, IP `92.5.233.201`).
  * **Arquitectura en OCI:** Corre en Docker mediante la red `bypass-net`, con el contenedor `bypass` (Spring Boot, variables de entorno en `~/bypass.env`) y el contenedor `bypass-db` (PostgreSQL `bypass_db` con persistencia en el volumen `bypass_pgdata`).
  * **Servicios retirados:** Render y Neon ya no forman parte de la arquitectura activa de ByPass (migrados para evitar el límite de 5 GB de Neon y la suspensión de Render).
* **Catálogo GTFS estático cargado en producción (`bypass_db`):**
  * **EMT Madrid (`EMT_MADRID` / `BUS_EMT`):** Importado a partir del GTFS oficial (`google_transit_M6.zip` del CRTM). Cuenta con **4.934 paradas**, **239 líneas**, **87.845 trips**, **2.247.094 stop_times**, **87.809 frecuencias**, **5 calendarios**, **36 excepciones** y **476 trazados (`shapes`)**.
  * **Metro de Madrid (`METRO_MADRID` / `METRO`):** **272 paradas** y **13 líneas**.
  * **Renfe Cercanías (`RENFE_CERCANIAS` / `CERCANIAS`):** **95 paradas** y **43 líneas**.
* **Sincronización en tiempo real:**
  * `GtfsRtSyncService` está activo sincronizando `TripUpdates` y `Alerts` de Renfe Cercanías Madrid.
  * El catálogo y los horarios de autobuses EMT están operativos en la aplicación.

## Próximos pasos

La hoja de ruta completa, con lo que te toca a ti y lo que se puede hacer sin ti, está en [`docs/ROADMAP.md`](docs/ROADMAP.md). Lo más urgente:

1. Reimportar los GTFS actuales (Metro caducado, L3 sin viajes, Renfe desfasado) y los de EMT, Metro Ligero e interurbanos (traen shapes: se verán las líneas por las calles).
2. Claves de EMT MobilityLabs / CRTM → nuevas `FuenteLlegadas` para buses en tiempo real.
3. Notificaciones push (Firebase) cuando una ruta guardada pasa a `ALTERADO`.
4. Llevar el mapa de la web a la app (mismo estilo, MapLibre nativo).
5. Checklist de seguridad antes de publicar.
