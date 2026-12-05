package com.bypass.backend.avisos;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * Avisos activos por línea: alertas oficiales (GTFS-RT) y reportes de la comunidad.
 * Una línea comercial (p. ej. la C4 de Renfe) tiene varios id_linea en el GTFS (uno por
 * sentido o variante), así que el estado se agrupa por operador + código de línea.
 */
@Service
public class AvisosService {

    public static final String EMAIL_SISTEMA = "sistema_gtfsrt@bypass.local";

    public enum Gravedad { NORMAL, AVISO, RETRASOS, GRAVE }

    public record Aviso(long id, String idLinea, String linea, String operador, String idParada,
                        String tipo, Gravedad gravedad, String descripcion, String fuente,
                        String estado, double confianza, OffsetDateTime creado, OffsetDateTime expira) {}

    private final JdbcTemplate jdbc;
    private final LoadingCache<String, List<Aviso>> cache;

    /** Viajeros distintos escribiendo en el chat de una línea para generar un aviso automático (0 = apagado). */
    private final int usuariosChat;
    private final int minutosChat;

    public AvisosService(JdbcTemplate jdbc,
                         @Value("${app.chat.usuarios-para-aviso:3}") int usuariosChat,
                         @Value("${app.chat.minutos-para-aviso:15}") int minutosChat) {
        this.jdbc = jdbc;
        this.usuariosChat = usuariosChat;
        this.minutosChat = minutosChat;
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofSeconds(30))
                .build(k -> cargar());
    }

    public List<Aviso> activos() {
        return cache.get("todos");
    }

    public void refrescar() {
        cache.invalidateAll();
    }

    public static String claveLinea(String operador, String codigo) {
        return (operador == null ? "" : operador) + "|" + (codigo == null ? "" : codigo.replace("-", "").toUpperCase());
    }

    /**
     * Familia de línea para los avisos: los ramales de Cercanías (C4a, C4b, C8a...) comparten
     * tramo con la línea madre, así que un aviso en la C4 también afecta a la C4a y la C4b.
     */
    public static String claveFamilia(String operador, String codigo) {
        String clave = claveLinea(operador, codigo);
        if (operador != null && operador.toUpperCase().contains("RENFE")) {
            return clave.replaceFirst("(\\|C\\d+)[A-Z]$", "$1");
        }
        return clave;
    }

    /** Peor gravedad activa por familia de línea (clave de {@link #claveFamilia}). */
    public Map<String, Aviso> peorPorLinea() {
        Map<String, Aviso> res = new HashMap<>();
        for (Aviso a : activos()) {
            if (a.linea() == null) continue;
            res.merge(claveFamilia(a.operador(), a.linea()), a,
                    (x, y) -> x.gravedad().compareTo(y.gravedad()) >= 0 ? x : y);
        }
        return res;
    }

    public List<Aviso> deLinea(String operador, String codigo) {
        String clave = claveFamilia(operador, codigo);
        return activos().stream()
                .filter(a -> a.linea() != null && claveFamilia(a.operador(), a.linea()).equals(clave))
                .toList();
    }

    private List<Aviso> cargar() {
        List<Aviso> res = new ArrayList<>(reportes());
        try {
            res.addAll(desdeChat());
        } catch (Exception e) {
            // El chat es un extra: si falla, siguen valiendo los reportes
        }
        return res;
    }

    /**
     * Avisos automáticos por actividad en el chat. Su id es negativo (no son reportes y no se
     * pueden votar) y caducan solos cuando el chat se calma.
     */
    private List<Aviso> desdeChat() {
        if (usuariosChat <= 0) return List.of();
        return jdbc.query("""
                SELECT m.clave_linea, MIN(m.id_linea) AS id_linea, COUNT(DISTINCT m.id_usuario) AS usuarios,
                       COUNT(*) AS mensajes, MIN(m.creado_en) AS desde, MAX(m.creado_en) AS hasta,
                       MAX(m.id_mensaje) AS ultimo,
                       (array_agg(m.texto ORDER BY m.creado_en DESC))[1:30] AS textos,
                       MODE() WITHIN GROUP (ORDER BY m.id_estacion) AS id_estacion
                FROM mensaje_linea m
                JOIN usuario u ON u.id_usuario = m.id_usuario
                WHERE NOT m.oculto AND u.email <> ?
                  AND m.creado_en > CURRENT_TIMESTAMP - make_interval(mins => ?)
                GROUP BY m.clave_linea
                HAVING COUNT(DISTINCT m.id_usuario) >= ?
                """, (rs, i) -> {
            String clave = rs.getString("clave_linea");
            int sep = clave.indexOf('|');
            List<String> textos = Arrays.asList((String[]) rs.getArray("textos").getArray());
            ActividadChat.Resultado r = ActividadChat.evaluar(rs.getInt("usuarios"), rs.getInt("mensajes"),
                    textos, minutosChat, usuariosChat);
            if (r == null) return null;
            OffsetDateTime hasta = rs.getObject("hasta", OffsetDateTime.class);
            return new Aviso(-rs.getLong("ultimo"), rs.getString("id_linea"),
                    sep >= 0 ? clave.substring(sep + 1) : clave, sep >= 0 ? clave.substring(0, sep) : null,
                    rs.getString("id_estacion"), "ACTIVIDAD_CHAT", r.gravedad(), r.descripcion(), "CHAT",
                    "PENDIENTE", 0.5, rs.getObject("desde", OffsetDateTime.class),
                    hasta.plusMinutes(minutosChat));
        }, EMAIL_SISTEMA, minutosChat, usuariosChat).stream().filter(Objects::nonNull).toList();
    }

    private List<Aviso> reportes() {
        return jdbc.query("""
                SELECT r.id_reporte, r.id_linea, l.codigo_corto, l.operador, r.id_estacion, r.tipo_incidencia,
                       r.descripcion, r.estado_verificacion, r.peso_confianza, r.creado_en, r.expira_en,
                       (u.email = ?) AS oficial
                FROM reporte_incidencia r
                JOIN usuario u ON u.id_usuario = r.id_usuario
                LEFT JOIN linea l ON l.id_linea = r.id_linea
                WHERE r.expira_en > CURRENT_TIMESTAMP
                  AND r.estado_verificacion IN ('CONFIRMADO', 'PENDIENTE')
                ORDER BY r.creado_en DESC
                """, (rs, i) -> {
            boolean oficial = rs.getBoolean("oficial");
            String tipo = rs.getString("tipo_incidencia");
            String estado = rs.getString("estado_verificacion");
            return new Aviso(
                    rs.getLong("id_reporte"),
                    rs.getString("id_linea"),
                    rs.getString("codigo_corto"),
                    rs.getString("operador"),
                    rs.getString("id_estacion"),
                    tipo,
                    gravedad(tipo, "CONFIRMADO".equals(estado)),
                    limpiar(rs.getString("descripcion")),
                    oficial ? "OFICIAL" : "COMUNIDAD",
                    estado,
                    rs.getDouble("peso_confianza"),
                    rs.getObject("creado_en", OffsetDateTime.class),
                    rs.getObject("expira_en", OffsetDateTime.class));
        }, EMAIL_SISTEMA);
    }

    /** Un reporte sin confirmar nunca bloquea una línea: como mucho avisa de retrasos. */
    static Gravedad gravedad(String tipo, boolean confirmado) {
        return switch (tipo) {
            case "CORTE_VIA", "AVERIA_TREN", "INFRAESTRUCTURA" -> confirmado ? Gravedad.GRAVE : Gravedad.RETRASOS;
            case "RETRASO" -> confirmado ? Gravedad.RETRASOS : Gravedad.AVISO;
            default -> Gravedad.AVISO;
        };
    }

    private static String limpiar(String descripcion) {
        if (descripcion == null) return null;
        return descripcion.replaceFirst("^\\[GTFS-RT:[^]]*]\\s*", "");
    }
}
