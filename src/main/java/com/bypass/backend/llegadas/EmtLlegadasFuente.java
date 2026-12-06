package com.bypass.backend.llegadas;

import com.bypass.backend.avisos.AvisosService;
import com.bypass.backend.horario.HorarioService;
import com.bypass.backend.horario.Red;
import com.bypass.backend.util.Modos;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Slf4j
@Component
public class EmtLlegadasFuente implements FuenteLlegadas {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private final RestClient restClient;
    private final HorarioService horarioService;
    private final AvisosService avisosService;
    private final boolean enabled;
    private final String email;
    private final String password;
    private final String passKey;
    private final String clientId;

    private volatile String cachedToken;
    private volatile Instant tokenExpiresAt = Instant.EPOCH;

    public EmtLlegadasFuente(
            HorarioService horarioService,
            AvisosService avisosService,
            @Value("${app.emt.enabled:true}") boolean enabled,
            @Value("${app.emt.base-url:https://openapi.emtmadrid.es}") String baseUrl,
            @Value("${app.emt.email:}") String email,
            @Value("${app.emt.password:}") String password,
            @Value("${app.emt.pass-key:}") String passKey,
            @Value("${app.emt.client-id:}") String clientId
    ) {
        this.horarioService = horarioService;
        this.avisosService = avisosService;
        this.enabled = enabled;
        this.email = email;
        this.password = password;
        this.passKey = passKey;
        this.clientId = clientId;
        this.restClient = RestClient.builder().baseUrl(baseUrl).build();
    }

    @Override
    public boolean soporta(String idParada, String operador) {
        if (!enabled) return false;
        if (operador != null && operador.toUpperCase().contains("EMT")) return true;
        return idParada != null && idParada.toLowerCase().startsWith("madrid_emt_");
    }

    @Override
    public List<LlegadaDTO> combinar(String idParada, List<LlegadaDTO> calculadas, ZonedDateTime ahora) {
        if (!tieneCredenciales()) {
            return calculadas;
        }

        String stopIdEmt = extraerStopIdEmt(idParada);
        if (stopIdEmt.isBlank()) {
            return calculadas;
        }

        try {
            String token = obtenerTokenValido();
            Map<String, String> body = Map.of(
                    "cultureInfo", "ES",
                    "Text_StopRequired_YN", "Y",
                    "Text_EstimationsRequired_YN", "Y",
                    "Text_IncidencesRequired_YN", "N"
            );

            JsonNode response = restClient.post()
                    .uri("/v2/transport/busemtmad/stops/{stopId}/arrives/", stopIdEmt)
                    .header("accessToken", token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);

            List<LlegadaDTO> enVivo = mapearLlegadas(idParada, stopIdEmt, response, ahora);
            if (enVivo.isEmpty()) {
                return calculadas;
            }

            // Sustituye las programadas de esta parada por las llegadas en vivo de EMT y conserva el resto
            List<LlegadaDTO> combinada = new ArrayList<>();
            for (LlegadaDTO item : calculadas) {
                if (!idParada.equals(item.idParada())) {
                    combinada.add(item);
                }
            }
            combinada.addAll(enVivo);
            return combinada;
        } catch (Exception ex) {
            log.warn("No se pudieron obtener llegadas EMT en vivo para parada {} ({}): {}",
                    idParada, stopIdEmt, ex.getMessage());
            return calculadas;
        }
    }

    private List<LlegadaDTO> mapearLlegadas(String idParada, String stopIdEmt, JsonNode response, ZonedDateTime ahora) {
        if (response == null || !response.path("data").isArray()) {
            return List.of();
        }

        Red red = horarioService.red();
        Integer idxParada = red.parada(idParada);
        String nombreParada = (idxParada != null && red.paradaNombre[idxParada] != null && !red.paradaNombre[idxParada].isBlank())
                ? red.paradaNombre[idxParada]
                : "Parada EMT " + stopIdEmt;
        String operador = (idxParada != null && red.paradaOperador[idxParada] != null)
                ? red.paradaOperador[idxParada]
                : "EMT_MADRID";
        String modo = (idxParada != null && red.paradaModo[idxParada] != null)
                ? red.paradaModo[idxParada]
                : Modos.BUS_EMT;

        Map<String, Red.LineaInfo> lineasPorCodigo = indexarLineasPorCodigo(red);
        Map<String, AvisosService.Aviso> avisosPorLinea = avisosService.peorPorLinea();

        List<LlegadaDTO> resultado = new ArrayList<>();
        LocalTime horaActual = ahora.toLocalTime();

        for (JsonNode bloque : response.get("data")) {
            JsonNode arrives = bloque.path("Arrive");
            if (!arrives.isArray()) continue;

            for (JsonNode item : arrives) {
                String linea = item.path("line").asText("").trim();
                if (linea.isEmpty()) continue;

                String destino = item.path("destination").asText("").trim();
                int segundos = item.path("estimateArrive").asInt(-1);
                if (segundos < 0) continue;

                int minutos = Math.max(0, segundos / 60);
                String horaEstimada = horaActual.plusSeconds(segundos).format(HH_MM);

                Red.LineaInfo info = lineasPorCodigo.get(LlegadasService.normalizarLinea(linea));
                String idLinea = info != null ? info.id() : "madrid_emt_" + linea;
                String color = info != null ? info.color() : "#005AA9";
                String colorTexto = info != null ? info.colorTexto() : "#FFFFFF";
                String modoLinea = info != null ? info.modo() : modo;
                String operadorLinea = info != null ? info.operador() : operador;

                AvisosService.Aviso aviso = avisosPorLinea.get(AvisosService.claveFamilia(operadorLinea, linea));
                String estadoLinea = aviso != null ? aviso.gravedad().name() : "NORMAL";

                String busId = item.path("bus").asText("");
                String idViaje = busId.isBlank() ? null : "emt_bus_" + busId;

                resultado.add(new LlegadaDTO(
                        idParada,
                        nombreParada,
                        idLinea,
                        linea,
                        color,
                        colorTexto,
                        modoLinea,
                        operadorLinea,
                        destino,
                        minutos,
                        horaEstimada,
                        horaEstimada,
                        0,
                        "TIEMPO_REAL",
                        "EN_HORA",
                        null,
                        estadoLinea,
                        idViaje
                ));
            }
        }
        return resultado;
    }

    private Map<String, Red.LineaInfo> indexarLineasPorCodigo(Red red) {
        Map<String, Red.LineaInfo> map = new HashMap<>();
        if (red == null || red.linea == null) return map;
        for (Red.LineaInfo li : red.linea) {
            if (li != null && li.codigo() != null && !li.codigo().isBlank()) {
                map.putIfAbsent(LlegadasService.normalizarLinea(li.codigo()), li);
            }
        }
        return map;
    }

    private String obtenerTokenValido() {
        String actual = this.cachedToken;
        if (actual != null && Instant.now().isBefore(this.tokenExpiresAt)) {
            return actual;
        }

        synchronized (this) {
            if (this.cachedToken != null && Instant.now().isBefore(this.tokenExpiresAt)) {
                return this.cachedToken;
            }

            var req = restClient.get()
                    .uri("/v1/mobilitylabs/user/login/")
                    .header("email", email)
                    .header("password", password);

            if (passKey != null && !passKey.isBlank()) {
                req = req.header("passKey", passKey);
            }
            if (clientId != null && !clientId.isBlank()) {
                req = req.header("X-ClientId", clientId);
            }

            JsonNode loginResp = req.retrieve().body(JsonNode.class);
            String token = loginResp != null
                    ? loginResp.path("data").path(0).path("accessToken").asText(null)
                    : null;

            if (token == null || token.isBlank()) {
                throw new IllegalStateException("MobilityLabs no devolvió accessToken en login");
            }

            int expSeg = loginResp.path("data").path(0).path("tokenSecExpiration").asInt(3600);
            int ttlSeg = Math.max(60, expSeg - 120);

            this.cachedToken = token;
            this.tokenExpiresAt = Instant.now().plusSeconds(ttlSeg);
            return token;
        }
    }

    private boolean tieneCredenciales() {
        return email != null && !email.isBlank() && password != null && !password.isBlank();
    }

    private String extraerStopIdEmt(String idParada) {
        if (idParada == null) return "";
        String limpio = idParada.trim();
        if (limpio.toLowerCase().startsWith("madrid_emt_")) {
            return limpio.substring("madrid_emt_".length());
        }
        return limpio;
    }
}