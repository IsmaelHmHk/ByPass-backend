package com.bypass.backend.favoritos;

import com.bypass.backend.avisos.AvisosService;
import com.bypass.backend.horario.HorarioService;
import com.bypass.backend.horario.Red;
import com.bypass.backend.llegadas.LlegadaDTO;
import com.bypass.backend.llegadas.LlegadasService;
import com.bypass.backend.llegadas.PanelLlegadasDTO;
import com.bypass.backend.planificador.ViajeDTOs.ItinerarioDTO;
import com.bypass.backend.planificador.ViajeDTOs.TramoDTO;
import com.bypass.backend.planificador.ViajeDTOs.ViajesRespuestaDTO;
import com.bypass.backend.planificador.ViajesService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.*;

/**
 * "Mis paradas" (con sus próximas llegadas) y "mis rutas" (casa → trabajo) con su estado:
 * si la ruta de siempre tiene una incidencia, se dice y se propone la alternativa ByPass.
 */
@Service
@RequiredArgsConstructor
public class FavoritosService {

    private static final Logger log = LoggerFactory.getLogger(FavoritosService.class);
    public static final int MAX_PARADAS = 20;
    public static final int MAX_RUTAS = 10;
    public static final List<String> DIAS = List.of("LUN", "MAR", "MIE", "JUE", "VIE", "SAB", "DOM");
    /** Si la hora habitual cae dentro de este margen, se consulta para esa hora en vez de para ahora. */
    private static final int MARGEN_HORA_HABITUAL_MIN = 180;

    private final JdbcTemplate jdbc;
    private final HorarioService horarios;
    private final LlegadasService llegadas;
    private final ViajesService viajes;

    // ------------------------------------------------------------------ paradas

    public record ParadaFavoritaDTO(String idParada, String alias, String nombre, List<LlegadaDTO> proximas,
                                    List<AvisosService.Aviso> avisos) {}

    public List<ParadaFavoritaDTO> paradas(long idUsuario, boolean conLlegadas) {
        Red red = horarios.red();
        return jdbc.query("SELECT id_estacion, alias FROM parada_favorita WHERE id_usuario = ? ORDER BY creado_en",
                (rs, i) -> {
                    String id = rs.getString(1);
                    String alias = rs.getString(2);
                    Integer p = red.parada(id);
                    String nombre = p != null ? red.paradaNombre[p] : id;
                    if (!conLlegadas || p == null) return new ParadaFavoritaDTO(id, alias, nombre, List.of(), List.of());
                    PanelLlegadasDTO panel = llegadas.panel(id, true, null, 6);
                    return new ParadaFavoritaDTO(id, alias, nombre, panel.llegadas(), panel.avisos());
                }, idUsuario);
    }

    public void guardarParada(long idUsuario, String idParada, String alias) {
        if (horarios.red().parada(idParada) == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Parada no encontrada: " + idParada);
        }
        Integer total = jdbc.queryForObject("""
                SELECT count(*) FROM parada_favorita WHERE id_usuario = ? AND id_estacion <> ?
                """, Integer.class, idUsuario, idParada);
        if (total != null && total >= MAX_PARADAS) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Como mucho puedes guardar " + MAX_PARADAS + " paradas.");
        }
        jdbc.update("""
                INSERT INTO parada_favorita (id_usuario, id_estacion, alias) VALUES (?, ?, ?)
                ON CONFLICT (id_usuario, id_estacion) DO UPDATE SET alias = EXCLUDED.alias
                """, idUsuario, idParada, limpiar(alias));
    }

    public void borrarParada(long idUsuario, String idParada) {
        if (jdbc.update("DELETE FROM parada_favorita WHERE id_usuario = ? AND id_estacion = ?", idUsuario, idParada) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Esa parada no está en tus favoritas.");
        }
    }

    // ------------------------------------------------------------------ rutas

    public record RutaRequest(
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 60) String nombre,
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 80) String desde,
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 80) String hasta,
            LocalTime horaHabitual,
            @jakarta.validation.constraints.Size(max = 7) List<String> dias,
            Boolean soloAccesible) {}

    public record RutaGuardadaDTO(long id, String nombre, String desde, String nombreDesde, String hasta,
                                  String nombreHasta, LocalTime horaHabitual, List<String> dias, boolean soloAccesible) {}

    /**
     * @param estado     OK, AVISO (avisos leves), RETRASOS, ALTERADO (incidencia grave: usa la alternativa),
     *                   SIN_SERVICIO o SIN_DATOS
     * @param seUsaHoy   según los días marcados
     * @param habitual   la opción de siempre cuando está afectada (si no, null)
     */
    public record EstadoRutaDTO(RutaGuardadaDTO ruta, String estado, String mensaje, boolean seUsaHoy,
                                String horaConsulta, ItinerarioDTO recomendada, ItinerarioDTO habitual) {}

    public List<RutaGuardadaDTO> rutas(long idUsuario) {
        Red red = horarios.red();
        return jdbc.query("""
                SELECT id_ruta, nombre, desde, hasta, hora_habitual, dias, solo_accesible
                FROM ruta_guardada WHERE id_usuario = ? ORDER BY id_ruta
                """, (rs, i) -> {
            java.sql.Time hora = rs.getTime(5);
            return new RutaGuardadaDTO(rs.getLong(1), rs.getString(2),
                    rs.getString(3), nombrePunto(red, rs.getString(3)),
                    rs.getString(4), nombrePunto(red, rs.getString(4)),
                    hora != null ? hora.toLocalTime() : null, diasDesdeBits(rs.getInt(6)), rs.getBoolean(7));
        }, idUsuario);
    }

    public RutaGuardadaDTO crearRuta(long idUsuario, RutaRequest req) {
        validar(req);
        Integer total = jdbc.queryForObject("SELECT count(*) FROM ruta_guardada WHERE id_usuario = ?", Integer.class, idUsuario);
        if (total != null && total >= MAX_RUTAS) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Como mucho puedes guardar " + MAX_RUTAS + " rutas.");
        }
        Long id = jdbc.queryForObject("""
                INSERT INTO ruta_guardada (id_usuario, nombre, desde, hasta, hora_habitual, dias, solo_accesible)
                VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id_ruta
                """, Long.class, idUsuario, limpiar(req.nombre()), req.desde().replace(" ", ""), req.hasta().replace(" ", ""),
                req.horaHabitual() != null ? java.sql.Time.valueOf(req.horaHabitual()) : null,
                diasABits(req.dias()), Boolean.TRUE.equals(req.soloAccesible()));
        return ruta(idUsuario, id);
    }

    public RutaGuardadaDTO actualizarRuta(long idUsuario, long idRuta, RutaRequest req) {
        validar(req);
        int n = jdbc.update("""
                UPDATE ruta_guardada SET nombre = ?, desde = ?, hasta = ?, hora_habitual = ?, dias = ?, solo_accesible = ?
                WHERE id_ruta = ? AND id_usuario = ?
                """, limpiar(req.nombre()), req.desde().replace(" ", ""), req.hasta().replace(" ", ""),
                req.horaHabitual() != null ? java.sql.Time.valueOf(req.horaHabitual()) : null,
                diasABits(req.dias()), Boolean.TRUE.equals(req.soloAccesible()), idRuta, idUsuario);
        if (n == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Ruta no encontrada.");
        return ruta(idUsuario, idRuta);
    }

    public void borrarRuta(long idUsuario, long idRuta) {
        if (jdbc.update("DELETE FROM ruta_guardada WHERE id_ruta = ? AND id_usuario = ?", idRuta, idUsuario) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Ruta no encontrada.");
        }
    }

    /** Estado de todas las rutas guardadas, para la pantalla de inicio de la app. */
    public List<EstadoRutaDTO> estadoRutas(long idUsuario) {
        ZonedDateTime ahora = horarios.ahora();
        List<EstadoRutaDTO> res = new ArrayList<>();
        for (RutaGuardadaDTO r : rutas(idUsuario)) {
            boolean hoy = r.dias().contains(DIAS.get(ahora.getDayOfWeek().getValue() - 1));
            LocalTime hora = horaConsulta(ahora.toLocalTime(), r.horaHabitual());
            ViajesRespuestaDTO viaje;
            try {
                viaje = viajes.planificar(r.desde(), r.hasta(), ahora.toLocalDate(), hora, r.soloAccesible(), null);
            } catch (ResponseStatusException e) {
                res.add(new EstadoRutaDTO(r, "SIN_DATOS", e.getReason(), hoy, hhmm(hora), null, null));
                continue;
            } catch (RuntimeException e) {
                log.warn("No se pudo calcular la ruta guardada {}: {}", r.id(), e.toString());
                res.add(new EstadoRutaDTO(r, "SIN_DATOS", "No se ha podido calcular la ruta ahora mismo.", hoy, hhmm(hora), null, null));
                continue;
            }
            res.add(clasificar(r, viaje, hoy, hhmm(hora)));
        }
        return res;
    }

    // ------------------------------------------------------------------ lógica pura (con tests)

    static EstadoRutaDTO clasificar(RutaGuardadaDTO r, ViajesRespuestaDTO viaje, boolean hoy, String hora) {
        List<ItinerarioDTO> its = viaje.itinerarios().stream()
                .filter(i -> i.tramos().stream().anyMatch(t -> "TRANSPORTE".equals(t.tipo())))
                .toList();
        if (its.isEmpty()) {
            return new EstadoRutaDTO(r, "SIN_SERVICIO", "No hay servicio en las próximas horas.", hoy, hora, null, null);
        }
        ItinerarioDTO recomendada = its.getFirst();
        if (viaje.hayBypass()) {
            ItinerarioDTO habitual = its.stream().filter(i -> i.etiquetas().contains("AFECTADA_INCIDENCIA"))
                    .findFirst().orElse(null);
            return new EstadoRutaDTO(r, "ALTERADO", viaje.mensajeBypass(), hoy, hora, recomendada, habitual);
        }
        int peorRetraso = 0;
        String peorLinea = "NORMAL";
        String lineaConProblema = null;
        for (TramoDTO t : recomendada.tramos()) {
            if (!"TRANSPORTE".equals(t.tipo())) continue;
            peorRetraso = Math.max(peorRetraso, t.retrasoMin());
            if (rango(t.estadoLinea()) > rango(peorLinea)) {
                peorLinea = t.estadoLinea();
                lineaConProblema = t.linea();
            }
        }
        if ("GRAVE".equals(peorLinea)) {
            // Incidencia grave y el planificador no ha encontrado cómo evitarla
            return new EstadoRutaDTO(r, "ALTERADO", "Incidencia grave en la línea " + lineaConProblema
                    + " y no hay una alternativa mejor. Revisa los avisos antes de salir.", hoy, hora, recomendada, null);
        }
        if ("RETRASOS".equals(peorLinea)) {
            return new EstadoRutaDTO(r, "RETRASOS", "Hay retrasos reportados en la línea " + lineaConProblema + ".",
                    hoy, hora, recomendada, null);
        }
        if (peorRetraso >= 5) {
            return new EstadoRutaDTO(r, "RETRASOS", "Tu tren o bus va con " + peorRetraso + " min de retraso.",
                    hoy, hora, recomendada, null);
        }
        if ("AVISO".equals(peorLinea)) {
            return new EstadoRutaDTO(r, "AVISO", "Hay avisos en la línea " + lineaConProblema + ".", hoy, hora, recomendada, null);
        }
        return new EstadoRutaDTO(r, "OK", "Todo normal. Sal a las " + recomendada.salida() + ".", hoy, hora, recomendada, null);
    }

    /** La hora habitual si cae en las próximas 3 h; si no, ahora. */
    static LocalTime horaConsulta(LocalTime ahora, LocalTime habitual) {
        if (habitual == null) return ahora;
        int diff = (habitual.toSecondOfDay() - ahora.toSecondOfDay()) / 60;
        return diff > 0 && diff <= MARGEN_HORA_HABITUAL_MIN ? habitual : ahora;
    }

    static int diasABits(List<String> dias) {
        if (dias == null || dias.isEmpty()) return 127;
        int bits = 0;
        for (String d : dias) {
            int i = DIAS.indexOf(d == null ? "" : d.trim().toUpperCase());
            if (i < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Día no válido: " + d + ". Usa " + DIAS);
            bits |= 1 << i;
        }
        return bits;
    }

    static List<String> diasDesdeBits(int bits) {
        List<String> res = new ArrayList<>();
        for (int i = 0; i < 7; i++) if ((bits & (1 << i)) != 0) res.add(DIAS.get(i));
        return res;
    }

    // ------------------------------------------------------------------ ayudas

    private RutaGuardadaDTO ruta(long idUsuario, long idRuta) {
        return rutas(idUsuario).stream().filter(r -> r.id() == idRuta).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ruta no encontrada."));
    }

    private void validar(RutaRequest req) {
        if (req.nombre() == null || req.nombre().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ponle un nombre a la ruta (por ejemplo, \"Casa → Trabajo\").");
        }
        validarPunto(req.desde(), "origen");
        validarPunto(req.hasta(), "destino");
        if (req.desde().replace(" ", "").equals(req.hasta().replace(" ", ""))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El origen y el destino son el mismo.");
        }
    }

    private void validarPunto(String punto, String que) {
        if (punto == null || punto.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Falta el " + que + ".");
        String p = punto.replace(" ", "");
        if (p.contains(",")) {
            String[] partes = p.split(",", -1);
            if (partes.length != 2) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Coordenadas de " + que + " no válidas (usa lat,lon).");
            }
            try {
                double lat = Double.parseDouble(partes[0]);
                double lon = Double.parseDouble(partes[1]);
                // Comunidad de Madrid con margen
                if (lat < 39.7 || lat > 41.3 || lon < -4.8 || lon > -2.9) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El " + que + " está fuera de la Comunidad de Madrid.");
                }
            } catch (NumberFormatException e) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Coordenadas de " + que + " no válidas.");
            }
        } else if (horarios.red().parada(p) == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Parada de " + que + " no encontrada: " + p);
        }
    }

    private static String nombrePunto(Red red, String punto) {
        if (punto.contains(",")) return "Ubicación guardada";
        Integer p = red.parada(punto);
        return p != null ? red.paradaNombre[p] : punto;
    }

    private static String limpiar(String s) {
        if (s == null) return null;
        String t = s.replaceAll("[\\p{Cntrl}]", "").strip();
        return t.isEmpty() ? null : t;
    }

    private static int rango(String estado) {
        return switch (estado == null ? "" : estado) {
            case "GRAVE" -> 3;
            case "RETRASOS" -> 2;
            case "AVISO" -> 1;
            default -> 0;
        };
    }

    private static String hhmm(LocalTime t) {
        return String.format("%02d:%02d", t.getHour(), t.getMinute());
    }
}
