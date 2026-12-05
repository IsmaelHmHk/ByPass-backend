package com.bypass.backend.horario;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Date;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Carga la red y los horarios de cada día desde la BD y los guarda en memoria.
 * Se recargan solos cuando se importa un GTFS nuevo.
 */
@Slf4j
@Service
public class HorarioService {

    private final JdbcTemplate jdbc;
    private final JdbcTemplate jdbcStreaming;
    private final TransactionTemplate txLectura;
    private final ZoneId zona;
    private final double radioTransbordoM;
    private final double velocidadPie;
    private final double factorRodeo;

    private volatile Red red;
    private final Map<LocalDate, HorarioDia> porDia = new ConcurrentHashMap<>();
    private final Object candado = new Object();

    public HorarioService(JdbcTemplate jdbc,
                          PlatformTransactionManager txManager,
                          @Value("${app.horario.zona:Europe/Madrid}") String zona,
                          @Value("${app.planificador.radio-transbordo-m:350}") double radioTransbordoM,
                          @Value("${app.planificador.velocidad-pie:1.2}") double velocidadPie,
                          @Value("${app.planificador.factor-rodeo:1.3}") double factorRodeo) {
        this.jdbc = jdbc;
        this.jdbcStreaming = new JdbcTemplate(jdbc.getDataSource());
        this.jdbcStreaming.setFetchSize(10_000);
        this.txLectura = new TransactionTemplate(txManager);
        this.txLectura.setReadOnly(true);
        this.zona = ZoneId.of(zona);
        this.radioTransbordoM = radioTransbordoM;
        this.velocidadPie = velocidadPie;
        this.factorRodeo = factorRodeo;
    }

    public ZoneId zona() {
        return zona;
    }

    public ZonedDateTime ahora() {
        return ZonedDateTime.now(zona);
    }

    /**
     * Precarga el horario de hoy en segundo plano para que la primera petición sea rápida.
     * La llama {@code AgrupacionParadasService} al arrancar, cuando las paradas ya están agrupadas.
     */
    public void precargar() {
        Thread.ofVirtual().name("precarga-horario").start(() -> {
            try {
                horario(ahora().toLocalDate());
            } catch (Exception e) {
                log.warn("No se pudo precargar el horario: {}", e.getMessage());
            }
        });
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void alImportar(GtfsImportadoEvent evento) {
        invalidar();
    }

    /** Pasada la medianoche se liberan los días que ya no hacen falta. */
    @Scheduled(cron = "0 15 4 * * *", zone = "Europe/Madrid")
    public void limpiarDiasViejos() {
        LocalDate ayer = ahora().toLocalDate().minusDays(1);
        porDia.keySet().removeIf(d -> d.isBefore(ayer));
    }

    public void invalidar() {
        synchronized (candado) {
            red = null;
            porDia.clear();
            respaldosUsados.clear();
        }
        log.info("Horarios en memoria invalidados; se recargarán en la próxima petición");
    }

    public Red red() {
        Red r = red;
        if (r != null) return r;
        synchronized (candado) {
            if (red == null) red = cargarRed();
            return red;
        }
    }

    public HorarioDia horario(LocalDate fecha) {
        HorarioDia h = porDia.get(fecha);
        if (h != null) return h;
        synchronized (candado) {
            h = porDia.get(fecha);
            if (h == null) {
                h = cargarHorario(fecha, red());
                porDia.put(fecha, h);
            }
            return h;
        }
    }

    // ------------------------------------------------------------------ carga

    private Red cargarRed() {
        long t0 = System.currentTimeMillis();
        List<Red.ParadaInput> paradas = jdbc.query("""
                SELECT id_estacion, nombre, codigo_parada, modo, operador, grupo, accesible_pmr,
                       latitud, longitud
                FROM estacion
                ORDER BY id_estacion
                """, (rs, i) -> new Red.ParadaInput(
                rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                rs.getString(6), rs.getBoolean(7), rs.getDouble(8), rs.getDouble(9)));
        List<Red.LineaInfo> lineas = jdbc.query("""
                SELECT id_linea, codigo_corto, nombre_largo, operador, modo, color_hex, color_texto
                FROM linea ORDER BY id_linea
                """, (rs, i) -> new Red.LineaInfo(
                rs.getString(1), rs.getString(2), limpiarNombreLinea(rs.getString(3)), rs.getString(4), rs.getString(5),
                rs.getString(6), rs.getString(7) != null ? rs.getString(7) : "#FFFFFF"));
        List<Red.EnlaceInput> enlaces = jdbc.query("""
                SELECT id_estacion_origen, id_estacion_destino, minutos_caminando FROM intercambiador_enlace
                """, (rs, i) -> new Red.EnlaceInput(rs.getString(1), rs.getString(2), rs.getInt(3) * 60));
        Red r = new Red(paradas, lineas, enlaces, radioTransbordoM, velocidadPie, factorRodeo);
        log.info("Red cargada: {} paradas, {} líneas ({} ms)", r.numParadas, r.lineaId.length,
                System.currentTimeMillis() - t0);
        return r;
    }

    private HorarioDia cargarHorario(LocalDate fecha, Red red) {
        long t0 = System.currentTimeMillis();
        Set<String> servicios = serviciosActivos(fecha);

        // Viajes activos ese día
        Map<String, Object[]> viajes = new HashMap<>();
        jdbc.query("SELECT trip_id, id_linea, service_id, headsign FROM gtfs_trip", rs -> {
            if (!servicios.contains(rs.getString(3))) return;
            Integer linea = red.linea(rs.getString(2));
            if (linea == null) return;
            viajes.put(rs.getString(1), new Object[]{linea, rs.getString(4)});
        });

        // Frecuencias (Metro)
        Map<String, List<int[]>> frecuencias = new HashMap<>();
        jdbc.query("SELECT trip_id, start_seconds, end_seconds, headway_secs FROM gtfs_frequency", rs -> {
            if (viajes.containsKey(rs.getString(1))) {
                frecuencias.computeIfAbsent(rs.getString(1), k -> new ArrayList<>())
                        .add(new int[]{rs.getInt(2), rs.getInt(3), rs.getInt(4)});
            }
        });

        List<HorarioDia.ViajeInput> resultado = new ArrayList<>();
        LectorViajes lector = new LectorViajes(red, viajes, frecuencias, resultado);
        // Streaming con cursor (fetchSize) dentro de una transacción de solo lectura
        txLectura.executeWithoutResult(st -> jdbcStreaming.query("""
                SELECT trip_id, id_estacion, arrival_seconds, departure_seconds
                FROM gtfs_stop_time
                ORDER BY trip_id, stop_sequence
                """, lector));
        lector.cerrar(); // el último viaje queda abierto al acabar el cursor

        HorarioDia h = new HorarioDia(fecha, red, resultado);
        log.info("Horario {} cargado: {} servicios, {} viajes, {} patrones ({} ms)",
                fecha, servicios.size(), h.numViajes, h.numPatrones, System.currentTimeMillis() - t0);
        return h;
    }

    /** Lee stop_times en streaming y va montando cada viaje (o sus repeticiones por frecuencia). */
    private static final class LectorViajes implements org.springframework.jdbc.core.RowCallbackHandler {
        private final Red red;
        private final Map<String, Object[]> viajes;
        private final Map<String, List<int[]>> frecuencias;
        private final List<HorarioDia.ViajeInput> salida;

        private String actual;
        private final List<Integer> paradas = new ArrayList<>();
        private final List<Integer> llegadas = new ArrayList<>();
        private final List<Integer> salidas = new ArrayList<>();

        LectorViajes(Red red, Map<String, Object[]> viajes, Map<String, List<int[]>> frecuencias,
                     List<HorarioDia.ViajeInput> salida) {
            this.red = red;
            this.viajes = viajes;
            this.frecuencias = frecuencias;
            this.salida = salida;
        }

        @Override
        public void processRow(java.sql.ResultSet rs) throws java.sql.SQLException {
            String trip = rs.getString(1);
            if (!trip.equals(actual)) {
                cerrar();
                actual = trip;
            }
            if (!viajes.containsKey(trip)) return;
            Integer parada = red.parada(rs.getString(2));
            if (parada == null) return;
            paradas.add(parada);
            llegadas.add(rs.getInt(3));
            salidas.add(rs.getInt(4));
        }

        void cerrar() {
            if (actual != null && paradas.size() >= 2) {
                Object[] meta = viajes.get(actual);
                int linea = (Integer) meta[0];
                String destino = meta[1] != null && !((String) meta[1]).isBlank()
                        ? com.bypass.backend.util.Texto.bonito((String) meta[1])
                        : red.paradaNombre[paradas.get(paradas.size() - 1)];
                int[] p = paradas.stream().mapToInt(Integer::intValue).toArray();
                int[] ll = llegadas.stream().mapToInt(Integer::intValue).toArray();
                int[] sa = salidas.stream().mapToInt(Integer::intValue).toArray();
                List<int[]> freq = frecuencias.get(actual);
                if (freq == null) {
                    salida.add(new HorarioDia.ViajeInput(actual, linea, destino, p, ll, sa, 0));
                } else {
                    // GTFS frequencies: los tiempos del viaje son una plantilla relativa a su primera salida
                    int base = sa[0];
                    for (int[] f : freq) {
                        for (int inicio = f[0]; inicio < f[1]; inicio += f[2]) {
                            int desfase = inicio - base;
                            int[] ll2 = new int[ll.length];
                            int[] sa2 = new int[sa.length];
                            for (int i = 0; i < ll.length; i++) {
                                ll2[i] = ll[i] + desfase;
                                sa2[i] = sa[i] + desfase;
                            }
                            salida.add(new HorarioDia.ViajeInput(actual, linea, destino, p, ll2, sa2, f[2]));
                        }
                    }
                }
            }
            paradas.clear();
            llegadas.clear();
            salidas.clear();
            actual = null;
        }
    }

    /** Estado de cada feed GTFS importado: de qué fecha a qué fecha es válido. */
    public record EstadoFeed(String prefijo, LocalDate validoDesde, LocalDate validoHasta,
                             boolean vigenteHoy, LocalDate respaldoHasta) {}

    private final Map<LocalDate, Map<String, LocalDate>> respaldosUsados = new ConcurrentHashMap<>();

    public List<EstadoFeed> estadoFeeds() {
        LocalDate hoy = ahora().toLocalDate();
        Map<String, LocalDate> respaldos = respaldosUsados.getOrDefault(hoy, Map.of());
        List<EstadoFeed> res = new ArrayList<>();
        jdbc.query("""
                SELECT service_id, start_date, end_date FROM gtfs_service_calendar
                UNION ALL
                SELECT service_id, fecha, fecha FROM gtfs_service_exception WHERE exception_type = 1
                """, rs -> {
            String feed = feedDe(rs.getString(1));
            LocalDate desde = rs.getDate(2).toLocalDate();
            LocalDate hasta = rs.getDate(3).toLocalDate();
            EstadoFeed previo = res.stream().filter(e -> e.prefijo().equals(feed)).findFirst().orElse(null);
            if (previo == null) {
                res.add(new EstadoFeed(feed, desde, hasta, false, null));
            } else {
                res.set(res.indexOf(previo), new EstadoFeed(feed,
                        desde.isBefore(previo.validoDesde()) ? desde : previo.validoDesde(),
                        hasta.isAfter(previo.validoHasta()) ? hasta : previo.validoHasta(), false, null));
            }
        });
        return res.stream()
                .map(e -> new EstadoFeed(e.prefijo(), e.validoDesde(), e.validoHasta(),
                        !hoy.isBefore(e.validoDesde()) && !hoy.isAfter(e.validoHasta()),
                        respaldos.get(e.prefijo())))
                .sorted(Comparator.comparing(EstadoFeed::prefijo))
                .toList();
    }

    /** "Parla      -Chamartín" (relleno del GTFS de Renfe) → "Parla - Chamartín". */
    static String limpiarNombreLinea(String nombre) {
        if (nombre == null) return "";
        return nombre.replaceAll("\\s*-\\s*", " - ").replaceAll("\\s+", " ").replaceAll("^ - | - $", "").trim();
    }

    /** "madrid_metro_4_I12..." → "madrid_metro_" (el prefijo con el que se importó el feed). */
    static String feedDe(String serviceId) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^([A-Za-z0-9]+_[A-Za-z0-9]+_)").matcher(serviceId);
        return m.find() ? m.group(1) : "";
    }

    /**
     * service_id activos en una fecha según calendar.txt y calendar_dates.txt.
     * <p>
     * Si un feed entero no tiene ningún servicio ese día porque su horario ha caducado
     * (pasa con el GTFS de Metro si no se actualiza), se usa como respaldo el último
     * periodo válido del mismo día de la semana y se deja constancia en el log y en /estado.
     */
    public Set<String> serviciosActivos(LocalDate fecha) {
        String dia = columnaDia(fecha);
        Date d = Date.valueOf(fecha);
        Set<String> activos = new HashSet<>(jdbc.queryForList(
                "SELECT service_id FROM gtfs_service_calendar WHERE " + dia + " = true AND start_date <= ? AND end_date >= ?",
                String.class, d, d));
        jdbc.query("SELECT service_id, exception_type FROM gtfs_service_exception WHERE fecha = ?", rs -> {
            if (rs.getInt(2) == 1) activos.add(rs.getString(1));
            else if (rs.getInt(2) == 2) activos.remove(rs.getString(1));
        }, d);

        // Respaldo para feeds caducados (solo hacia delante: un horario futuro no se usa en el pasado)
        Set<String> feedsConServicio = new HashSet<>();
        for (String s : activos) feedsConServicio.add(feedDe(s));
        Map<String, List<Object[]>> candidatosPorFeed = new HashMap<>();
        jdbc.query("SELECT service_id, end_date FROM gtfs_service_calendar WHERE " + dia + " = true AND end_date < ?",
                rs -> {
                    String feed = feedDe(rs.getString(1));
                    if (!feedsConServicio.contains(feed)) {
                        candidatosPorFeed.computeIfAbsent(feed, k -> new ArrayList<>())
                                .add(new Object[]{rs.getString(1), rs.getDate(2).toLocalDate()});
                    }
                }, d);
        for (var e : candidatosPorFeed.entrySet()) {
            LocalDate ultimo = e.getValue().stream().map(x -> (LocalDate) x[1]).max(LocalDate::compareTo).orElseThrow();
            e.getValue().stream().filter(x -> x[1].equals(ultimo)).forEach(x -> activos.add((String) x[0]));
            respaldosUsados.computeIfAbsent(fecha, k -> new ConcurrentHashMap<>()).put(e.getKey(), ultimo);
            log.warn("El GTFS '{}' no tiene servicio el {} (caducó el {}): se usa su último horario como respaldo. "
                    + "Importa un GTFS actualizado.", e.getKey(), fecha, ultimo);
        }
        return activos;
    }

    private static String columnaDia(LocalDate fecha) {
        return switch (fecha.getDayOfWeek()) {
            case MONDAY -> "lunes";
            case TUESDAY -> "martes";
            case WEDNESDAY -> "miercoles";
            case THURSDAY -> "jueves";
            case FRIDAY -> "viernes";
            case SATURDAY -> "sabado";
            case SUNDAY -> "domingo";
        };
    }
}
