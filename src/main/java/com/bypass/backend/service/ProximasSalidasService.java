package com.bypass.backend.service;

import com.bypass.backend.dto.SalidaDTO;
import com.bypass.backend.llegadas.LlegadaDTO;
import com.bypass.backend.llegadas.LlegadasService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/**
 * Compatibilidad con las rutas antiguas (/catalogo/...). La lógica real está en
 * {@link LlegadasService}; aquí solo se adapta al formato SalidaDTO de siempre.
 */
@Service
@RequiredArgsConstructor
public class ProximasSalidasService {

    private final LlegadasService llegadasService;

    public List<SalidaDTO> obtenerProximasSalidas(String idEstacion, int limite) {
        try {
            return llegadasService.panel(idEstacion, false, null, limite).llegadas().stream()
                    .map(ProximasSalidasService::aSalida)
                    .toList();
        } catch (ResponseStatusException e) {
            return List.of();
        }
    }

    static SalidaDTO aSalida(LlegadaDTO l) {
        String fuente = switch (l.fuente()) {
            case "TIEMPO_REAL" -> "EN_VIVO";
            case "FRECUENCIA" -> "FRECUENCIA";
            default -> "TEORICO";
        };
        String estado = switch (l.estado()) {
            case "RETRASADO" -> "RETRASADO";
            case "SUPRIMIDO" -> "SUPRIMIDO";
            default -> "NORMAL";
        };
        return new SalidaDTO(l.linea(), l.destino(), l.minutos(), l.hora(), fuente, estado);
    }
}
