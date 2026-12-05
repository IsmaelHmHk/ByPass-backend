package com.bypass.backend.comunidad;

import com.bypass.backend.avisos.AvisosService;
import com.bypass.backend.horario.HorarioService;
import com.bypass.backend.horario.Red;
import com.bypass.backend.util.Texto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

/**
 * Chat por línea: mensajes cortos de los viajeros ("en la L5 hay retrasos en Callao").
 * <ul>
 *   <li>Un chat por familia de línea: la C4, la C4a y la C4b comparten conversación.</li>
 *   <li>Los mensajes caducan solos (por defecto, 6 h): sirven para "lo que pasa ahora".</li>
 *   <li>Límites de envío por usuario, sin enlaces ni teléfonos.</li>
 *   <li>Un mensaje se oculta al acumular denuncias, si lo retira su autor o un moderador.</li>
 * </ul>
 */
@Service
public class ChatLineaService {

    private static final Logger log = LoggerFactory.getLogger(ChatLineaService.class);
    public static final Set<String> MOTIVOS_DENUNCIA = Set.of("SPAM", "OFENSIVO", "FALSO", "DATOS_PERSONALES", "OTRO");
    private static final BigDecimal CONFIANZA_MINIMA = new BigDecimal("0.30");

    private final JdbcTemplate jdbc;
    private final HorarioService horarios;
    private final AvisosService avisos;
    private final ChatEnVivo enVivo;
    private final int horasVida;
    private final int segundosEntreMensajes;
    private final int maxPorDiezMinutos;
    private final int denunciasParaOcultar;

    public ChatLineaService(JdbcTemplate jdbc, HorarioService horarios, AvisosService avisos, ChatEnVivo enVivo,
                            @Value("${app.chat.horas-vida:6}") int horasVida,
                            @Value("${app.chat.segundos-entre-mensajes:10}") int segundosEntreMensajes,
                            @Value("${app.chat.max-por-10-min:8}") int maxPorDiezMinutos,
                            @Value("${app.chat.denuncias-para-ocultar:3}") int denunciasParaOcultar) {
        this.jdbc = jdbc;
        this.horarios = horarios;
        this.avisos = avisos;
        this.enVivo = enVivo;
        this.horasVida = horasVida;
        this.segundosEntreMensajes = segundosEntreMensajes;
        this.maxPorDiezMinutos = maxPorDiezMinutos;
        this.denunciasParaOcultar = denunciasParaOcultar;
    }

    public record LineaChat(String idLinea, String codigo, String nombre, String color, String colorTexto,
                            String modo, String operador, String clave) {}

    /**
     * @param nivelAutor OFICIAL, MODERADOR, MUY_FIABLE, FIABLE o VIAJERO (según su historial de reportes)
     * @param propio     true si lo ha escrito quien consulta (para mostrar "borrar")
     */
    public record MensajeDTO(long id, String idLinea, String linea, String texto, String autor, String nivelAutor,
                             String idParada, String parada, OffsetDateTime creadoEn, long haceMin, boolean propio) {}

    public record ChatLineaDTO(LineaChat linea, List<MensajeDTO> mensajes, int mensajesUltimaHora, int conectados,
                               List<AvisosService.Aviso> avisos) {}

    public record Retirado(long id) {}

    // ------------------------------------------------------------------ lectura

    public LineaChat linea(String idLinea) {
        Red red = horarios.red();
        Integer l = red.linea(idLinea);
        if (l == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Línea no encontrada: " + idLinea);
        Red.LineaInfo li = red.linea[l];
        return new LineaChat(li.id(), li.codigo(), li.nombre(), li.color(), li.colorTexto(), li.modo(), li.operador(),
                AvisosService.claveFamilia(li.operador(), li.codigo()));
    }

    public ChatLineaDTO listar(String idLinea, Long antesDe, int limite, Long idUsuario) {
        LineaChat linea = linea(idLinea);
        int lim = Math.max(1, Math.min(limite, 100));
        long antes = antesDe != null ? antesDe : Long.MAX_VALUE;
        OffsetDateTime ahora = OffsetDateTime.now();
        List<MensajeDTO> mensajes = jdbc.query(SELECT_MENSAJE + """
                WHERE m.clave_linea = ? AND NOT m.oculto AND m.expira_en > CURRENT_TIMESTAMP AND m.id_mensaje < ?
                ORDER BY m.id_mensaje DESC
                LIMIT ?
                """, (rs, i) -> mapear(rs, idUsuario, ahora), linea.clave(), antes, lim);
        Integer ultimaHora = jdbc.queryForObject("""
                SELECT count(*) FROM mensaje_linea
                WHERE clave_linea = ? AND NOT oculto AND creado_en > CURRENT_TIMESTAMP - INTERVAL '1 hour'
                """, Integer.class, linea.clave());
        return new ChatLineaDTO(linea, mensajes, ultimaHora != null ? ultimaHora : 0, enVivo.conectados(linea.clave()),
                avisos.deLinea(linea.operador(), linea.codigo()));
    }

    public SseEmitter enVivo(String idLinea) {
        return enVivo.suscribir(linea(idLinea).clave());
    }

    // ------------------------------------------------------------------ escritura

    public MensajeDTO publicar(long idUsuario, String idLinea, String texto, String idParada) {
        LineaChat linea = linea(idLinea);
        Autor autor = autor(idUsuario);
        if (!autor.activo()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tu cuenta está desactivada.");
        if (!autor.moderador() && autor.confianza().compareTo(CONFIANZA_MINIMA) < 0) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Tu cuenta tiene el chat limitado por reportes falsos o denuncias.");
        }
        FiltroMensajes.Resultado limpio = FiltroMensajes.revisar(texto);
        if (!limpio.valido()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, limpio.error());
        if (idParada != null && horarios.red().parada(idParada) == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Parada no encontrada: " + idParada);
        }
        if (!autor.moderador()) comprobarLimites(idUsuario, linea.clave(), limpio.texto());

        Long id = jdbc.queryForObject("""
                INSERT INTO mensaje_linea (clave_linea, id_linea, id_estacion, id_usuario, texto, expira_en)
                VALUES (?, ?, ?, ?, ?, CURRENT_TIMESTAMP + make_interval(hours => ?))
                RETURNING id_mensaje
                """, Long.class, linea.clave(), linea.idLinea(), idParada, idUsuario, limpio.texto(), horasVida);

        OffsetDateTime ahora = OffsetDateTime.now();
        MensajeDTO paraTodos = jdbc.queryForObject(SELECT_MENSAJE + "WHERE m.id_mensaje = ?",
                (rs, i) -> mapear(rs, null, ahora), id);
        enVivo.publicar(linea.clave(), "mensaje", paraTodos);
        log.info("Chat {}: mensaje {} del usuario {}", linea.clave(), id, idUsuario);
        return copiaPropia(paraTodos);
    }

    @Transactional
    public void denunciar(long idUsuario, long idMensaje, String motivo) {
        if (!MOTIVOS_DENUNCIA.contains(motivo)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Motivo no válido. Usa uno de: " + MOTIVOS_DENUNCIA);
        }
        List<Long> autores = jdbc.queryForList(
                "SELECT id_usuario FROM mensaje_linea WHERE id_mensaje = ? AND NOT oculto", Long.class, idMensaje);
        if (autores.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Mensaje no encontrado.");
        if (autores.getFirst() == idUsuario) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No puedes denunciar tu propio mensaje.");
        }
        int nuevas = jdbc.update("""
                INSERT INTO denuncia_mensaje (id_mensaje, id_usuario, motivo) VALUES (?, ?, ?)
                ON CONFLICT DO NOTHING
                """, idMensaje, idUsuario, motivo);
        if (nuevas == 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "Ya has denunciado este mensaje.");

        // La denuncia de un moderador lo retira al momento
        int umbral = autor(idUsuario).moderador() ? 1 : denunciasParaOcultar;
        List<String> ocultado = jdbc.queryForList("""
                UPDATE mensaje_linea
                SET num_denuncias = num_denuncias + 1,
                    oculto = num_denuncias + 1 >= ?,
                    motivo_oculto = CASE WHEN num_denuncias + 1 >= ? THEN 'DENUNCIAS' END
                WHERE id_mensaje = ? AND NOT oculto
                RETURNING CASE WHEN oculto THEN clave_linea END
                """, String.class, umbral, umbral, idMensaje);
        if (!ocultado.isEmpty() && ocultado.getFirst() != null) {
            avisarRetirado(ocultado.getFirst(), idMensaje);
        }
    }

    public void retirar(long idUsuario, boolean esModerador, long idMensaje) {
        List<Long> autores = jdbc.queryForList(
                "SELECT id_usuario FROM mensaje_linea WHERE id_mensaje = ? AND NOT oculto", Long.class, idMensaje);
        if (autores.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Mensaje no encontrado.");
        boolean propio = autores.getFirst() == idUsuario;
        if (!propio && !esModerador) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Solo puedes borrar tus propios mensajes.");
        }
        List<String> claves = jdbc.queryForList("""
                UPDATE mensaje_linea SET oculto = TRUE, motivo_oculto = ?
                WHERE id_mensaje = ? AND NOT oculto
                RETURNING clave_linea
                """, String.class, propio ? "AUTOR" : "MODERADOR", idMensaje);
        if (!claves.isEmpty()) avisarRetirado(claves.getFirst(), idMensaje);
    }

    /** Los mensajes caducados se guardan una semana más por si hay que revisar alguna denuncia. */
    @Scheduled(cron = "0 17 4 * * *")
    public void limpiar() {
        int borrados = jdbc.update("DELETE FROM mensaje_linea WHERE expira_en < CURRENT_TIMESTAMP - INTERVAL '7 days'");
        if (borrados > 0) log.info("Chat: borrados {} mensajes caducados", borrados);
    }

    // ------------------------------------------------------------------ ayudas

    private void comprobarLimites(long idUsuario, String clave, String texto) {
        var reciente = jdbc.queryForMap("""
                SELECT count(*) AS n, max(creado_en) AS ultimo
                FROM mensaje_linea
                WHERE id_usuario = ? AND creado_en > CURRENT_TIMESTAMP - INTERVAL '10 minutes'
                """, idUsuario);
        long n = ((Number) reciente.get("n")).longValue();
        Object ultimo = reciente.get("ultimo");
        if (ultimo != null) {
            OffsetDateTime u = ultimo instanceof OffsetDateTime o ? o
                    : ((java.sql.Timestamp) ultimo).toInstant().atOffset(java.time.ZoneOffset.UTC);
            long segundos = Duration.between(u, OffsetDateTime.now()).toSeconds();
            if (segundos < segundosEntreMensajes) {
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                        "Espera " + (segundosEntreMensajes - segundos) + " s antes de enviar otro mensaje.");
            }
        }
        if (n >= maxPorDiezMinutos) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Has enviado muchos mensajes seguidos. Prueba en unos minutos.");
        }
        Integer repetidos = jdbc.queryForObject("""
                SELECT count(*) FROM mensaje_linea
                WHERE id_usuario = ? AND clave_linea = ? AND lower(texto) = lower(?)
                  AND creado_en > CURRENT_TIMESTAMP - INTERVAL '30 minutes'
                """, Integer.class, idUsuario, clave, texto);
        if (repetidos != null && repetidos > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ya has enviado ese mismo mensaje hace poco.");
        }
    }

    private void avisarRetirado(String clave, long idMensaje) {
        Runnable enviar = () -> enVivo.publicar(clave, "oculto", new Retirado(idMensaje));
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    enviar.run();
                }
            });
        } else {
            enviar.run();
        }
    }

    private record Autor(boolean activo, BigDecimal confianza, boolean moderador) {}

    private Autor autor(long idUsuario) {
        List<Autor> a = jdbc.query("SELECT activo, trust_score, rol FROM usuario WHERE id_usuario = ?",
                (rs, i) -> new Autor(rs.getBoolean(1), rs.getBigDecimal(2), esModerador(rs.getString(3))), idUsuario);
        if (a.isEmpty()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Usuario no encontrado.");
        return a.getFirst();
    }

    static boolean esModerador(String rol) {
        return "MODERADOR".equals(rol) || "ADMIN".equals(rol);
    }

    static String nivel(String email, String rol, BigDecimal confianza) {
        if (AvisosService.EMAIL_SISTEMA.equals(email)) return "OFICIAL";
        if (esModerador(rol)) return "MODERADOR";
        double c = confianza != null ? confianza.doubleValue() : 1.0;
        if (c >= 3.5) return "MUY_FIABLE";
        if (c >= 2.0) return "FIABLE";
        return "VIAJERO";
    }

    private static final String SELECT_MENSAJE = """
            SELECT m.id_mensaje, m.id_linea, l.codigo_corto, m.texto, u.nombre, u.email, u.rol, u.trust_score,
                   m.id_estacion, e.nombre AS parada, m.creado_en, m.id_usuario
            FROM mensaje_linea m
            JOIN usuario u ON u.id_usuario = m.id_usuario
            LEFT JOIN linea l ON l.id_linea = m.id_linea
            LEFT JOIN estacion e ON e.id_estacion = m.id_estacion
            """;

    private static MensajeDTO mapear(ResultSet rs, Long idUsuario, OffsetDateTime ahora) throws SQLException {
        OffsetDateTime creado = rs.getObject("creado_en", OffsetDateTime.class);
        String parada = rs.getString("parada");
        return new MensajeDTO(
                rs.getLong("id_mensaje"),
                rs.getString("id_linea"),
                rs.getString("codigo_corto"),
                rs.getString("texto"),
                rs.getString("nombre"),
                nivel(rs.getString("email"), rs.getString("rol"), rs.getBigDecimal("trust_score")),
                rs.getString("id_estacion"),
                parada != null ? Texto.bonito(parada) : null,
                creado,
                Math.max(0, Duration.between(creado, ahora).toMinutes()),
                idUsuario != null && idUsuario == rs.getLong("id_usuario"));
    }

    private static MensajeDTO copiaPropia(MensajeDTO m) {
        return new MensajeDTO(m.id(), m.idLinea(), m.linea(), m.texto(), m.autor(), m.nivelAutor(), m.idParada(),
                m.parada(), m.creadoEn(), m.haceMin(), true);
    }
}
