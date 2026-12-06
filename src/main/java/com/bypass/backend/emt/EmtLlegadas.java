package com.bypass.backend.emt;

import com.bypass.backend.horario.HorarioService;
import com.bypass.backend.horario.Red;
import com.bypass.backend.llegadas.FuenteLlegadas;
import com.bypass.backend.llegadas.LlegadaDTO;
import com.bypass.backend.llegadas.PanelLlegadasDTO;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Llegadas en vivo de los autobuses de EMT a una parada. Sirve tanto para las paradas que
 * vienen de la propia API de EMT ({@code EMT_<código>}, ver {@link EmtParadas}) como para las
 * de un GTFS de EMT importado: en ambos casos sustituye el horario por lo que dice EMT.
 */
@Component
public class EmtLlegadas implements FuenteLlegadas {

    public static final String OPERADOR = "EMT_MADRID";
    public static final String MODO = "BUS_EMT";
    /** Azul EMT */
    static final String COLOR = "#1F5FA8";
    /** EMT pone 999999 cuando el bus está a más de 20 minutos. */
    private static final int LEJOS = 999_999;
    private static final Pattern CODIGO = Pattern.compile("(\\d+)$");

    record Bus(String linea, String destino, int segundos, int metros, String idBus, Double lat, Double lon) {}

    private final EmtCliente cliente;
    private final EmtParadas paradas;
    /** Para dar a cada bus el id y el color de su línea en el GTFS de EMT, si está importado. */
    private final ObjectProvider<HorarioService> horarios;
    private volatile Red redIndexada;
    private volatile Map<String, Red.LineaInfo> lineasEmt = Map.of();
    /** Una llamada por parada cada 20 s como mucho, aunque la pidan muchos usuarios a la vez. */
    private final Cache<String, List<Bus>> cache = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofSeconds(20))
            .maximumSize(2_000)
            .build();

    @Autowired
    public EmtLlegadas(EmtCliente cliente, EmtParadas paradas, ObjectProvider<HorarioService> horarios) {
        this.cliente = cliente;
        this.paradas = paradas;
        this.horarios = horarios;
    }

    EmtLlegadas(EmtCliente cliente, EmtParadas paradas) {
        this(cliente, paradas, null);
    }

    /** Líneas de EMT del horario por código ("27", "N1"). Solo de EMT: el "1" de Metro no es el bus 1. */
    private Red.LineaInfo lineaDelGtfs(String codigo) {
        HorarioService h = horarios == null ? null : horarios.getIfAvailable();
        if (h == null) return null;
        try {
            Red red = h.red();
            if (red != redIndexada) {
                Map<String, Red.LineaInfo> m = new HashMap<>();
                for (Red.LineaInfo li : red.linea) {
                    if (li != null && OPERADOR.equals(li.operador()) && li.codigo() != null)
                        m.putIfAbsent(li.codigo().trim().toUpperCase(), li);
                }
                lineasEmt = m;
                redIndexada = red;
            }
            return lineasEmt.get(codigo.trim().toUpperCase());
        } catch (Exception e) {
            return null;
        }
    }

    static Optional<String> codigo(String idParada) {
        Matcher m = CODIGO.matcher(idParada);
        return m.find() ? Optional.of(m.group(1)) : Optional.empty();
    }

    @Override
    public boolean soporta(String idParada, String operador) {
        return cliente.activo() && OPERADOR.equals(operador) && codigo(idParada).isPresent();
    }

    /** Paradas de EMT: las descargadas de su API (EMT_72) o las del GTFS del CRTM (madrid_emt_72). */
    static boolean esDeEmt(String idParada) {
        return idParada.startsWith(EmtParadas.PREFIJO) || idParada.startsWith("madrid_emt_");
    }

    @Override
    public PanelLlegadasDTO.ParadaRef paradaSinHorario(String idParada) {
        if (!cliente.activo() || !esDeEmt(idParada) || codigo(idParada).isEmpty()) return null;
        String cod = codigo(idParada).get();
        String nombre = paradas.nombre(idParada).orElse("Parada " + cod);
        return new PanelLlegadasDTO.ParadaRef(idParada, nombre, cod, MODO, OPERADOR);
    }

    @Override
    public List<LlegadaDTO> combinar(String idParada, List<LlegadaDTO> calculadas, ZonedDateTime ahora) {
        Optional<String> cod = codigo(idParada);
        if (cod.isEmpty()) return calculadas;
        List<Bus> buses = cache.get(cod.get(), c -> cliente.llegadas(c).map(EmtLlegadas::leer).orElse(null));
        if (buses == null) return calculadas; // la API no contesta: se queda el horario si lo hay

        String nombre = paradas.nombre(idParada).orElse(idParada);
        List<LlegadaDTO> salida = new ArrayList<>();
        for (LlegadaDTO l : calculadas) if (!l.idParada().equals(idParada)) salida.add(l);
        for (Bus b : buses) {
            int min = b.segundos() >= LEJOS ? 21 : b.segundos() / 60;
            ZonedDateTime llega = ahora.plusSeconds(b.segundos() >= LEJOS ? 21 * 60 : b.segundos());
            String hora = "%02d:%02d".formatted(llega.getHour(), llega.getMinute());
            Red.LineaInfo li = lineaDelGtfs(b.linea());
            salida.add(new LlegadaDTO(idParada, nombre,
                    li != null ? li.id() : "EMT_" + b.linea(), b.linea(),
                    li != null && li.color() != null ? li.color() : COLOR,
                    li != null && li.colorTexto() != null ? li.colorTexto() : "#FFFFFF",
                    MODO, OPERADOR,
                    b.destino(), min, hora, hora, 0, "TIEMPO_REAL", "EN_HORA", null, "NORMAL",
                    b.idBus() == null ? null : "EMT_BUS_" + b.idBus()));
        }
        return salida;
    }

    /** Respuesta de /stops/{id}/arrives/: data[0].Arrive[] */
    static List<Bus> leer(JsonNode r) {
        List<Bus> buses = new ArrayList<>();
        for (JsonNode a : r.path("data").path(0).path("Arrive")) {
            String linea = a.path("line").asString("").trim();
            if (linea.isEmpty()) continue;
            JsonNode c = a.path("geometry").path("coordinates");
            buses.add(new Bus(
                    linea,
                    titulo(a.path("destination").asString("")),
                    Math.max(0, a.path("estimateArrive").asInt(LEJOS)),
                    a.path("DistanceBus").asInt(-1),
                    a.path("bus").isMissingNode() || a.path("bus").isNull() ? null : a.path("bus").asString(),
                    c.size() >= 2 ? c.get(1).asDouble() : null,
                    c.size() >= 2 ? c.get(0).asDouble() : null));
        }
        return buses;
    }

    /** "PLAZA CASTILLA" -> "Plaza Castilla" (sin tocar siglas cortas ni números). */
    static String titulo(String s) {
        String t = s.trim().replaceAll("\\s+", " ");
        if (t.isEmpty() || !t.equals(t.toUpperCase())) return t;
        StringBuilder b = new StringBuilder();
        for (String w : t.toLowerCase().split(" ")) {
            if (!b.isEmpty()) b.append(' ');
            boolean menor = b.length() > 0 && (w.equals("de") || w.equals("del") || w.equals("la") || w.equals("las")
                    || w.equals("los") || w.equals("el") || w.equals("y"));
            b.append(menor || w.isEmpty() ? w : Character.toUpperCase(w.charAt(0)) + w.substring(1));
        }
        // También tras guion, barra o paréntesis: "Cibeles-Casa de America", "Hospital (Urgencias)"
        StringBuilder r = new StringBuilder(b);
        for (int i = 1; i < r.length(); i++) {
            char p = r.charAt(i - 1);
            if (p == '-' || p == '/' || p == '(') r.setCharAt(i, Character.toUpperCase(r.charAt(i)));
        }
        return r.toString();
    }
}
