# ByPass: hoja de ruta

Qué está hecho, qué falta y quién tiene que hacerlo. Actualizado en diciembre de 2026.

Leyenda: ✅ hecho · 🔧 se puede hacer sin ti · 👤 te toca a ti (cuentas, claves, decisiones) · 💡 idea para más adelante

---

## 1. Hecho

| Bloque | Qué |
|---|---|
| Base de datos y datos | Flyway (V1–V5), importador GTFS multioperador con shapes, agrupación de paradas por sitio |
| Llegadas | Panel tipo Adif para cualquier parada, con tiempo real de Renfe y respaldo si el GTFS caduca |
| Planificador | RAPTOR propio con transbordos a pie, tiempo real, modo ByPass y trazado de cada tramo |
| Comunidad | Reportes con votos, chat por línea en vivo con moderación, **avisos automáticos desde el chat** |
| Favoritos | Paradas con llegadas y rutas guardadas con su estado ByPass |
| Puntualidad | Historial de retrasos de Cercanías y "a esta hora suele ir con X min" |
| Mapa | Web de pruebas mobile-first con mapa vectorial, paradas, rutas y líneas dibujadas |
| Trenes en vivo | `/vehiculos`: dónde va cada tren o metro ahora (horario + retraso en vivo de Renfe), con sus próximas paradas para moverlo en el mapa; trenes en 3D en la web |
| Rutas de calle a calle | Buscador de direcciones (Photon/OSM) en la web, opciones agrupadas, paso a paso y trayecto dibujado; los tramos a pie van por las calles (enrutador peatonal de OSM, sin clave) |
| Buses EMT | Con la clave de MobilityLabs: todas las paradas de EMT (se descargan solas cada día) y llegadas de los buses en vivo en el panel |
| Mis sitios | Casa, Trabajo y viajes guardados en la web (en el propio móvil, sin cuenta) |
| En marcha | Modo que guía el viaje: qué hacer ahora, avance solo con la ubicación, "bájate en la próxima", pantalla encendida |
| Salud técnica | `/estado/salud`, `HEALTHCHECK` en Docker, CI en GitHub Actions, 48 tests |

---

## 2. Te toca a ti 👤

| # | Qué | Por qué importa | Cómo |
|---|---|---|---|
| 1 | **Reimportar los GTFS** (Metro, ML, EMT, interurbanos, Renfe actual) | Metro caducó, falta la L3, y sin EMT/interurbanos no hay buses. Además traen los trazados: las líneas se verán por las calles | ZIP del portal de datos abiertos del CRTM → `./scripts/importar-gtfs.sh` |
| 2 | **Poner la clave de EMT en Render** | Paradas y llegadas en vivo de los buses EMT (el código ya está) | En Render → Environment: `EMT_CLIENT_ID` + `EMT_PASS_KEY` (de tu aplicación en MobilityLabs) o `EMT_EMAIL` + `EMT_PASSWORD` (tu cuenta) |
| 3 | **Preguntar al CRTM por tiempo real de interurbanos** | Es el gran hueco de la Comunidad | `gtfs_crtm@madrid.org` |
| 4 | **Proyecto de Firebase (FCM)** | Avisar al móvil cuando tu ruta se altera | Crear el proyecto y pasar las credenciales |
| 5 | **Moderadores** | El chat necesita alguien con criterio | Rol `MODERADOR` en `usuario` |
| 6 | **Añadir el repo de la app a la sesión** | Para llevar el mapa nuevo a la app | Añadirlo en la configuración de la sesión |
| 7 | **Seguridad antes de publicar** | Hoy está abierto a propósito para probar | Checklist de `ANALISIS_Y_PLAN_BASE.md`, sección 4 |
| 8 | **Dónde se despliega** | Sin servidor no hay app pública | Cualquier sitio con Docker y Postgres; ya hay `Dockerfile` con healthcheck |

---

## 3. Siguiente, sin depender de ti 🔧

Por orden de impacto:

1. **Puntualidad en el planificador**: que cada tramo de Cercanías diga "suele ir con 4 min de retraso" y que el modo ByPass lo use para el margen de los transbordos.
2. **Compartir un viaje** con un enlace y **web instalable** (PWA) para tenerla como app en el móvil.
3. **Avisos del chat más difíciles de engañar**: contar menos las cuentas anónimas recién creadas y los textos repetidos entre cuentas.
4. **Notificaciones preparadas**: guardar el token del móvil y tener la cola de avisos lista, para que con Firebase solo falte enchufar el envío.
5. **Accesibilidad completa**: ascensores y paradas accesibles en el panel y en el mapa (el GTFS lo trae en `wheelchair_boarding`).
6. **Límite de peticiones** en las rutas públicas (el planificador es lo más caro).
7. **Tests de integración** de `/viajes` y el chat con una base de datos de prueba (Testcontainers o el Postgres del CI).
8. **Más pulido en la web**: modo oscuro y fondo con nombres de calles en español.

---

## 4. Más adelante 💡

- **"Sal ya"** como notificación: avisar 5 min antes de tu hora habitual con el estado de la ruta.
- **Ocupación** a partir del termómetro de vagones y del chat ("va petado").
- **Bici y patinete** (BiciMAD tiene datos abiertos) como modo más del planificador.
- **Mapa de incidencias** en vivo de toda la red.
- **Panel para operadores** con la analítica de reportes (`log_analitica_operador`).
- **Widgets** del móvil con tu parada favorita.
