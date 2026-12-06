package com.bypass.backend.emt;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

/**
 * Cliente de la API de EMT Madrid (MobilityLabs, openapi.emtmadrid.es).
 * <p>
 * Se activa solo si hay credenciales en las variables de entorno: o bien las de una
 * aplicación ({@code EMT_CLIENT_ID} + {@code EMT_PASS_KEY}), o bien las de la cuenta
 * ({@code EMT_EMAIL} + {@code EMT_PASSWORD}). Con ellas pide un token (dura un día),
 * lo guarda y lo renueva solo cuando caduca o la API lo rechaza.
 */
@Slf4j
@Component
public class EmtCliente {

    /** La API contesta {@code code} "00"/"01" si va bien; el resto son errores (token caducado, límite...). */
    private static boolean ok(JsonNode r) {
        String c = r.path("code").asString("");
        return c.equals("00") || c.equals("01");
    }

    private final String base;
    private final String clientId;
    private final String passKey;
    private final String email;
    private final String password;
    private final Clock reloj;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(6))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private final JsonMapper json = JsonMapper.builder().build();

    private volatile String token;
    private volatile Instant caduca = Instant.EPOCH;

    @Autowired
    public EmtCliente(@Value("${app.emt.enabled:true}") boolean habilitado,
                      @Value("${app.emt.base-url:https://openapi.emtmadrid.es}") String base,
                      @Value("${app.emt.client-id:}") String clientId,
                      @Value("${app.emt.pass-key:}") String passKey,
                      @Value("${app.emt.email:}") String email,
                      @Value("${app.emt.password:}") String password) {
        // EMT_ENABLED=false apaga EMT aunque haya credenciales
        this(base, habilitado ? clientId : "", habilitado ? passKey : "", habilitado ? email : "",
                habilitado ? password : "", Clock.systemUTC());
    }

    EmtCliente(String base, String clientId, String passKey, String email, String password, Clock reloj) {
        this.base = base.replaceAll("/+$", "");
        this.clientId = clientId.trim();
        this.passKey = passKey.trim();
        this.email = email.trim();
        this.password = password.trim();
        this.reloj = reloj;
        if (activo()) log.info("EMT MobilityLabs activado ({})", conApp() ? "credenciales de aplicación" : "cuenta de usuario");
    }

    private boolean conApp() {
        return !clientId.isEmpty() && !passKey.isEmpty();
    }

    /** ¿Hay credenciales? Si no, todo lo de EMT se queda apagado sin hacer ruido. */
    public boolean activo() {
        return conApp() || (!email.isEmpty() && !password.isEmpty());
    }

    /** Llegadas en vivo a una parada (código numérico de EMT, el del poste). */
    public Optional<JsonNode> llegadas(String codigoParada) {
        String cuerpo = """
                {"cultureInfo":"ES","Text_StopRequired_YN":"Y","Text_EstimationsRequired_YN":"Y",\
                "Text_IncidencesRequired_YN":"N","DateTime_Referenced_Incidencies_YYYYMMDD":"%s"}"""
                .formatted(LocalDate.now(reloj).format(DateTimeFormatter.BASIC_ISO_DATE));
        return llamar("POST", "/v2/transport/busemtmad/stops/" + codigoParada + "/arrives/", cuerpo);
    }

    /** Todas las paradas de la red con su posición y sus líneas. */
    public Optional<JsonNode> paradas() {
        return llamar("POST", "/v1/transport/busemtmad/stops/list/", "{}");
    }

    private Optional<JsonNode> llamar(String metodo, String ruta, String cuerpo) {
        if (!activo()) return Optional.empty();
        for (int intento = 0; intento < 2; intento++) {
            String t = token(intento > 0);
            if (t == null) return Optional.empty();
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(base + ruta))
                        .timeout(Duration.ofSeconds(10))
                        .header("accessToken", t)
                        .header("Content-Type", "application/json")
                        .method(metodo, cuerpo == null ? HttpRequest.BodyPublishers.noBody()
                                : HttpRequest.BodyPublishers.ofString(cuerpo))
                        .build();
                HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString());
                if (r.statusCode() == 401 || r.statusCode() == 403) continue; // token rechazado: otro
                if (r.statusCode() >= 400) {
                    log.warn("EMT {} -> HTTP {}", ruta, r.statusCode());
                    return Optional.empty();
                }
                JsonNode n = json.readTree(r.body());
                if (ok(n)) return Optional.of(n);
                String code = n.path("code").asString("");
                // 80 = token caducado o no válido: se pide otro y se reintenta una vez
                if (code.equals("80") || code.equals("81")) continue;
                log.warn("EMT {} -> code {} ({})", ruta, code, n.path("description").asString(""));
                return Optional.empty();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return Optional.empty();
            } catch (Exception e) {
                log.warn("EMT {} falló: {}", ruta, e.toString());
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    private synchronized String token(boolean forzar) {
        Instant ahora = reloj.instant();
        if (!forzar && ahora.isBefore(caduca)) return token; // vale el que hay (o null si el login falló hace poco)
        try {
            JsonNode n = null;
            int estado = 0;
            // La v2 es la actual; la v1 sigue funcionando en muchas cuentas: si una falla, la otra
            for (String version : new String[]{"v2", "v1"}) {
                HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + "/" + version + "/mobilitylabs/user/login/"))
                        .timeout(Duration.ofSeconds(10))
                        .GET();
                if (conApp()) b.header("X-ClientId", clientId).header("passKey", passKey);
                else b.header("email", email).header("password", password);
                HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
                estado = r.statusCode();
                try {
                    n = json.readTree(r.body());
                } catch (Exception noEsJson) {
                    n = null;
                }
                if (n != null && ok(n) && !n.path("data").path(0).path("accessToken").asString("").isEmpty()) break;
            }
            JsonNode d = n == null ? null : n.path("data").path(0);
            String t = d == null ? "" : d.path("accessToken").asString("");
            if (n == null || !ok(n) || t.isEmpty()) {
                log.warn("EMT: no se pudo iniciar sesión (HTTP {}, code {}: {})", estado,
                        n == null ? "-" : n.path("code").asString(""), n == null ? "" : n.path("description").asString(""));
                token = null;
                // No martillear la API con credenciales malas: un minuto de pausa
                caduca = ahora.plusSeconds(60);
                return null;
            }
            long dura = d.path("tokenSecExpiration").asLong(86_400);
            token = t;
            caduca = ahora.plusSeconds(Math.max(60, dura - 300));
            return token;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            log.warn("EMT: error al iniciar sesión: {}", e.toString());
            return null;
        }
    }
}
