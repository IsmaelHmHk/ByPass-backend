package com.bypass.backend.llegadas;

import com.bypass.backend.avisos.AvisosService;

import java.time.OffsetDateTime;
import java.util.List;

public record PanelLlegadasDTO(
        String idParada,
        String nombre,
        List<ParadaRef> paradasIncluidas,
        OffsetDateTime generado,
        String tiempoRealActualizado,
        List<LlegadaDTO> llegadas,
        List<AvisosService.Aviso> avisos
) {
    public record ParadaRef(String idParada, String nombre, String codigo, String modo, String operador) {}
}
