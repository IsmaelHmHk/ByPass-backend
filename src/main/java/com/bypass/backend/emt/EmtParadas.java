package com.bypass.backend.emt;

import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Paradas de EMT descargadas de su API: así salen en el mapa, en "Cerca" y en el buscador
 * aunque no se haya importado el GTFS de EMT. Se guardan en {@code estacion} con id
 * {@code EMT_<código del poste>} y se refrescan una vez al día.
 */
@Slf4j
@Component
public class EmtParadas {

    public static final String PREFIJO = "EMT_";

    record Parada(String codigo, String nombre, double lat, double lon, List<String> lineas) {}

    private final EmtCliente cliente;
    private final JdbcTemplate jdbc;
    private final Map<String, String> nombres = new ConcurrentHashMap<>();

    public EmtParadas(EmtCliente cliente, JdbcTemplate jdbc) {
        this.cliente = cliente;
        this.jdbc = jdbc;
    }

    public Optional<String> nombre(String idParada) {
        String n = nombres.get(idParada);
        if (n != null) return Optional.of(n);
        try {
            List<String> r = jdbc.queryForList("SELECT nombre FROM estacion WHERE id_estacion = ?", String.class, idParada);
            if (!r.isEmpty()) {
                nombres.put(idParada, r.get(0));
                return Optional.of(r.get(0));
            }
        } catch (Exception ignorada) {
            // sin base de datos (tests): sin nombre
        }
        return Optional.empty();
    }

    @Scheduled(initialDelayString = "${app.emt.paradas-retraso-ms:20000}", fixedDelayString = "${app.emt.paradas-cada-ms:86400000}")
    public void sincronizar() {
        if (!cliente.activo()) return;
        // Si ya está importado el GTFS de EMT, sus paradas ya están (madrid_emt_<poste>) y las
        // llegadas en vivo se enganchan a ellas: descargarlas otra vez solo duplicaría el mapa
        // y gastaría memoria.
        if (hayGtfsDeEmt()) {
            int borradas = jdbc.update("DELETE FROM estacion WHERE id_estacion LIKE 'EMT!_%' ESCAPE '!'");
            log.info("EMT: hay GTFS de EMT importado; se usan sus paradas para el tiempo real{}",
                    borradas > 0 ? " (" + borradas + " paradas duplicadas quitadas)" : "");
            return;
        }
        Optional<JsonNode> r = cliente.paradas();
        if (r.isEmpty()) {
            log.warn("EMT: no se pudieron descargar las paradas");
            return;
        }
        List<Parada> ps = leer(r.get());
        if (ps.isEmpty()) {
            log.warn("EMT: la lista de paradas ha llegado vacía");
            return;
        }
        List<Object[]> filas = new ArrayList<>(ps.size());
        for (Parada p : ps) {
            filas.add(new Object[]{PREFIJO + p.codigo(), p.nombre(), p.lat(), p.lon(), p.codigo(),
                    EmtLlegadas.OPERADOR, EmtLlegadas.MODO, p.nombre().toLowerCase()});
            nombres.put(PREFIJO + p.codigo(), p.nombre());
        }
        jdbc.batchUpdate("""
                INSERT INTO estacion (id_estacion, nombre, latitud, longitud, codigo_parada, operador, modo,
                                      nombre_normalizado, nucleo, tiene_enlace_bus)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'MADRID', true)
                ON CONFLICT (id_estacion) DO UPDATE SET
                    nombre = EXCLUDED.nombre, latitud = EXCLUDED.latitud, longitud = EXCLUDED.longitud,
                    codigo_parada = EXCLUDED.codigo_parada, nombre_normalizado = EXCLUDED.nombre_normalizado
                """, filas);
        log.info("EMT: {} paradas actualizadas", ps.size());
    }

    private boolean hayGtfsDeEmt() {
        Integer n = jdbc.queryForObject(
                "SELECT count(*) FROM estacion WHERE operador = ? AND id_estacion NOT LIKE 'EMT!_%' ESCAPE '!'",
                Integer.class, EmtLlegadas.OPERADOR);
        return n != null && n > 500;
    }

    /** Respuesta de /stops/list/: data[] con node (código), name, lines y geometry. */
    static List<Parada> leer(JsonNode r) {
        List<Parada> ps = new ArrayList<>();
        for (JsonNode n : r.path("data")) {
            String cod = texto(n, "node", "stop", "stopId").replaceAll("\\D", "");
            JsonNode c = n.path("geometry").path("coordinates");
            if (cod.isEmpty() || c.size() < 2) continue;
            double lon = c.get(0).asDouble(), lat = c.get(1).asDouble();
            // Fuera de Madrid o coordenadas a cero: dato roto
            if (lat < 40.0 || lat > 41.0 || lon < -4.2 || lon > -3.3) continue;
            List<String> lineas = new ArrayList<>();
            for (JsonNode l : n.path("lines")) {
                // "27/1" = línea 27, sentido 1
                String s = l.isObject() ? l.path("label").asString(l.path("line").asString("")) : l.asString("");
                s = s.replaceAll("/.*$", "").trim();
                if (!s.isEmpty() && !lineas.contains(s)) lineas.add(s);
            }
            String nombre = EmtLlegadas.titulo(texto(n, "name", "stopName", "nombre"));
            ps.add(new Parada(cod, nombre.isEmpty() ? "Parada " + cod : nombre, lat, lon, lineas));
        }
        return ps;
    }

    private static String texto(JsonNode n, String... claves) {
        for (String k : claves) {
            String v = n.path(k).asString("");
            if (!v.isBlank()) return v.trim();
        }
        return "";
    }
}
