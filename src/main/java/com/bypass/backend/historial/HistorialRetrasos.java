package com.bypass.backend.historial;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.time.*;
import java.util.*;

/**
 * Historial de retrasos por línea y franja horaria, a partir del tiempo real que ya llega
 * (Cercanías). Con él se puede avisar de que "a esta hora suele ir con X min de retraso"
 * aunque ahora mismo no haya datos en vivo.
 */
@Service
public class HistorialRetrasos {

    private static final Logger log = LoggerFactory.getLogger(HistorialRetrasos.class);
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    /** Días hacia atrás que se usan para la estadística. */
    static final int DIAS_ESTADISTICA = 28;
    /** Por debajo de esto no se da una cifra: serían cuatro trenes sueltos. */
    static final int MIN_VIAJES = 6;
    /** Un tren se considera puntual si va con menos de esto. */
    static final int UMBRAL_PUNTUAL_SEG = 180;

    public enum TipoDia { LABORABLE, SABADO, FESTIVO }

    public record Muestra(String tripId, String claveLinea, String idLinea, int retrasoSeg, boolean cancelado) {}

    public record FranjaDTO(int hora, int viajes, double retrasoMedioMin, int retrasoHabitualMin,
                            int pctPuntuales, int pctMasDe5Min, int cancelados) {}

    public record PuntualidadDTO(String claveLinea, String tipoDia, int dias, int viajes, int pctPuntuales,
                                 List<FranjaDTO> franjas, FranjaDTO ahora, String resumen) {}

    private final JdbcTemplate jdbc;
    private final Clock reloj;
    private final LoadingCache<String, Map<TipoDia, Map<Integer, FranjaDTO>>> cache;

    @Autowired
    public HistorialRetrasos(JdbcTemplate jdbc) {
        this(jdbc, Clock.system(MADRID));
    }

    HistorialRetrasos(JdbcTemplate jdbc, Clock reloj) {
        this.jdbc = jdbc;
        this.reloj = reloj;
        this.cache = Caffeine.newBuilder()
                .maximumSize(500)
                .expireAfterWrite(Duration.ofMinutes(30))
                .build(this::calcular);
    }

    /**
     * Guarda lo visto en una sincronización: el peor retraso del viaje en el día y el último.
     * Va en su propia transacción para que un fallo aquí no tumbe la sincronización de trenes.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registrar(Collection<Muestra> muestras) {
        if (muestras.isEmpty()) return;
        ZonedDateTime ahora = ZonedDateTime.now(reloj);
        Date fecha = Date.valueOf(ahora.toLocalDate());
        int hora = ahora.getHour();
        List<Object[]> filas = new ArrayList<>(muestras.size());
        for (Muestra m : muestras) {
            int r = Math.max(0, m.retrasoSeg());
            filas.add(new Object[]{fecha, m.tripId(), m.claveLinea(), m.idLinea(), hora, r, r, m.cancelado()});
        }
        try {
            jdbc.batchUpdate("""
                    INSERT INTO retraso_viaje (fecha, trip_id, clave_linea, id_linea, hora, retraso_max_seg,
                                               retraso_ultimo_seg, cancelado)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (fecha, trip_id) DO UPDATE SET
                        retraso_max_seg = GREATEST(retraso_viaje.retraso_max_seg, EXCLUDED.retraso_max_seg),
                        retraso_ultimo_seg = EXCLUDED.retraso_ultimo_seg,
                        cancelado = retraso_viaje.cancelado OR EXCLUDED.cancelado,
                        visto_en = CURRENT_TIMESTAMP
                    """, filas);
        } catch (Exception e) {
            log.warn("No se pudo guardar el historial de retrasos: {}", e.getMessage());
        }
    }

    /** Puntualidad de una línea (clave de familia, p. ej. "RENFE_CERCANIAS|C4") para el tipo de día de hoy. */
    public PuntualidadDTO puntualidad(String claveLinea) {
        ZonedDateTime ahora = ZonedDateTime.now(reloj);
        TipoDia tipo = tipoDia(ahora.toLocalDate());
        Map<Integer, FranjaDTO> porHora = cache.get(claveLinea).getOrDefault(tipo, Map.of());
        List<FranjaDTO> franjas = porHora.values().stream()
                .sorted(Comparator.comparingInt(FranjaDTO::hora)).toList();
        int viajes = franjas.stream().mapToInt(FranjaDTO::viajes).sum();
        int puntuales = (int) Math.round(franjas.stream()
                .mapToDouble(f -> f.viajes() * f.pctPuntuales() / 100.0).sum());
        FranjaDTO actual = porHora.get(ahora.getHour());
        return new PuntualidadDTO(claveLinea, tipo.name(), DIAS_ESTADISTICA, viajes,
                viajes == 0 ? 0 : Math.round(100f * puntuales / viajes), franjas, actual, resumen(actual));
    }

    /** Minutos de retraso habituales a esta hora, o 0 si no hay datos suficientes o suele ir bien. */
    public int retrasoHabitualAhora(String claveLinea) {
        FranjaDTO f = puntualidad(claveLinea).ahora();
        return f == null ? 0 : f.retrasoHabitualMin();
    }

    /** Frase corta para la app; null si no hay datos suficientes. */
    static String resumen(FranjaDTO f) {
        if (f == null) return null;
        if (f.retrasoHabitualMin() < 2) {
            return "A esta hora suele ir puntual (" + f.pctPuntuales() + "% de los trenes a su hora)";
        }
        return "A esta hora suele ir con unos " + f.retrasoHabitualMin() + " min de retraso ("
                + f.pctMasDe5Min() + "% de los trenes más de 5 min tarde)";
    }

    static TipoDia tipoDia(LocalDate d) {
        return switch (d.getDayOfWeek()) {
            case SATURDAY -> TipoDia.SABADO;
            case SUNDAY -> TipoDia.FESTIVO;
            default -> TipoDia.LABORABLE;
        };
    }

    private Map<TipoDia, Map<Integer, FranjaDTO>> calcular(String claveLinea) {
        LocalDate hoy = LocalDate.now(reloj);
        // Para cada tipo de día y hora: nº de viajes, media, mediana, % puntuales, % > 5 min
        Map<TipoDia, Map<Integer, List<int[]>>> datos = new EnumMap<>(TipoDia.class);
        jdbc.query("""
                SELECT fecha, hora, retraso_max_seg, cancelado
                FROM retraso_viaje
                WHERE clave_linea = ? AND fecha >= ? AND fecha < ?
                """, rs -> {
            TipoDia t = tipoDia(rs.getDate("fecha").toLocalDate());
            datos.computeIfAbsent(t, k -> new HashMap<>())
                    .computeIfAbsent(rs.getInt("hora"), k -> new ArrayList<>())
                    .add(new int[]{rs.getInt("retraso_max_seg"), rs.getBoolean("cancelado") ? 1 : 0});
        }, claveLinea, Date.valueOf(hoy.minusDays(DIAS_ESTADISTICA)), Date.valueOf(hoy));
        // Hoy se excluye: el día en curso sesgaría la estadística con trenes a medio recorrido

        Map<TipoDia, Map<Integer, FranjaDTO>> res = new EnumMap<>(TipoDia.class);
        datos.forEach((tipo, porHora) -> porHora.forEach((hora, lista) -> {
            FranjaDTO f = franja(hora, lista);
            if (f != null) res.computeIfAbsent(tipo, k -> new HashMap<>()).put(hora, f);
        }));
        return res;
    }

    /** Estadística de una franja; null si hay pocos viajes para fiarse. */
    static FranjaDTO franja(int hora, List<int[]> viajes) {
        List<Integer> retrasos = new ArrayList<>();
        int cancelados = 0;
        for (int[] v : viajes) {
            if (v[1] == 1) cancelados++;
            else retrasos.add(v[0]);
        }
        if (retrasos.size() < MIN_VIAJES) return null;
        Collections.sort(retrasos);
        double media = retrasos.stream().mapToInt(Integer::intValue).average().orElse(0) / 60.0;
        int mediana = retrasos.get(retrasos.size() / 2);
        long puntuales = retrasos.stream().filter(r -> r < UMBRAL_PUNTUAL_SEG).count();
        long tarde = retrasos.stream().filter(r -> r > 300).count();
        return new FranjaDTO(hora, retrasos.size(), Math.round(media * 10) / 10.0,
                Math.round(mediana / 60f),
                Math.round(100f * puntuales / retrasos.size()),
                Math.round(100f * tarde / retrasos.size()),
                cancelados);
    }

    @Scheduled(cron = "0 41 4 * * *")
    public void limpiar() {
        int n = jdbc.update("DELETE FROM retraso_viaje WHERE fecha < ?",
                Date.valueOf(LocalDate.now(reloj).minusDays(60)));
        if (n > 0) log.info("Historial de retrasos: {} viajes antiguos borrados", n);
    }
}
