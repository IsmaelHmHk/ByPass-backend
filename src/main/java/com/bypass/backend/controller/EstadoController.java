package com.bypass.backend.controller;

import com.bypass.backend.horario.HorarioService;
import com.bypass.backend.tiemporeal.EstadoTiempoReal;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Salud de los datos: qué horarios hay cargados, si están caducados y cuándo llegó el último dato en vivo. */
@RestController
@RequestMapping("/api/v1/estado")
public class EstadoController {

    /** Si el tiempo real está activado y lleva más que esto sin llegar, se avisa. */
    static final Duration TIEMPO_REAL_PARADO = Duration.ofMinutes(5);

    private final HorarioService horarios;
    private final EstadoTiempoReal tiempoReal;
    private final JdbcTemplate jdbc;
    private final boolean tiempoRealActivado;
    private final Instant arranque = Instant.now();

    public EstadoController(HorarioService horarios, EstadoTiempoReal tiempoReal, JdbcTemplate jdbc,
                            @Value("${app.gtfsrt.enabled:true}") boolean tiempoRealActivado) {
        this.horarios = horarios;
        this.tiempoReal = tiempoReal;
        this.jdbc = jdbc;
        this.tiempoRealActivado = tiempoRealActivado;
    }

    public record EstadoDTO(String horaServidor, List<HorarioService.EstadoFeed> horarios,
                            String tiempoRealUltimaSincronizacion, int viajesConTiempoReal) {}

    /**
     * @param estado     UP (todo bien), DEGRADADO (funciona, pero con datos viejos o sin tiempo real)
     *                   o DOWN (sin base de datos: no se puede servir nada)
     * @param problemas  qué falla, en castellano, para mirarlo de un vistazo
     */
    public record SaludDTO(String estado, Map<String, String> comprobaciones, List<String> problemas) {}

    @GetMapping
    public EstadoDTO estado() {
        return new EstadoDTO(horarios.ahora().toString(), horarios.estadoFeeds(),
                tiempoReal.ultimaSincronizacion() != null ? tiempoReal.ultimaSincronizacion().toString() : null,
                tiempoReal.viajesConDatos());
    }

    /**
     * Comprobación de salud para Docker, el balanceador o un monitor externo: 200 si el servicio
     * puede atender (aunque sea degradado), 503 si no hay base de datos.
     */
    @GetMapping("/salud")
    public ResponseEntity<SaludDTO> salud() {
        Map<String, String> c = new LinkedHashMap<>();
        List<String> problemas = new ArrayList<>();
        boolean caido = false;

        try {
            jdbc.queryForObject("SELECT 1", Integer.class);
            c.put("baseDeDatos", "OK");
        } catch (Exception e) {
            c.put("baseDeDatos", "ERROR");
            problemas.add("No hay conexión con la base de datos");
            caido = true;
        }

        if (!caido) {
            try {
                List<HorarioService.EstadoFeed> feeds = horarios.estadoFeeds();
                long caducados = feeds.stream().filter(f -> !f.vigenteHoy()).count();
                c.put("horarios", feeds.isEmpty() ? "SIN_DATOS" : caducados == 0 ? "OK" : "CADUCADOS_" + caducados);
                if (feeds.isEmpty()) problemas.add("No hay horarios GTFS importados");
                for (HorarioService.EstadoFeed f : feeds) {
                    if (!f.vigenteHoy()) {
                        problemas.add("Horario " + f.prefijo() + " caducado (válido hasta " + f.validoHasta()
                                + (f.respaldoHasta() != null ? ", se usa como respaldo" : "") + ")");
                    }
                }
            } catch (Exception e) {
                c.put("horarios", "ERROR");
                problemas.add("No se pudo cargar el horario: " + e.getMessage());
            }
        }

        if (!tiempoRealActivado) {
            c.put("tiempoReal", "DESACTIVADO");
        } else {
            Instant ultima = tiempoReal.ultimaSincronizacion();
            Instant referencia = ultima != null ? ultima : arranque;
            boolean parado = referencia.isBefore(Instant.now().minus(TIEMPO_REAL_PARADO));
            c.put("tiempoReal", ultima == null ? (parado ? "SIN_DATOS" : "ARRANCANDO") : parado ? "PARADO" : "OK");
            if (parado) problemas.add("No llega tiempo real de Renfe desde hace más de "
                    + TIEMPO_REAL_PARADO.toMinutes() + " min");
        }

        String estado = caido ? "DOWN" : problemas.isEmpty() ? "UP" : "DEGRADADO";
        return ResponseEntity.status(caido ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.OK)
                .body(new SaludDTO(estado, c, problemas));
    }
}
