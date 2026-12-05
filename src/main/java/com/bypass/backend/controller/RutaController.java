package com.bypass.backend.controller;

import com.bypass.backend.dto.RutaBusquedaDTO;
import com.bypass.backend.dto.RutaHabitualEstadoDTO.ConsultaRequest;
import com.bypass.backend.dto.RutaHabitualEstadoDTO.EstadoResponse;
import com.bypass.backend.service.PlanificadorService;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Rutas antiguas, mantenidas para no romper el frontend. Para pantallas nuevas usa
 * {@code GET /api/v1/viajes}, que acepta coordenadas y devuelve más detalle.
 * Se han eliminado /rutas/calcular y /rutas/alternativas (dependían de un grafo y de
 * alternativas escritas a mano que ya no existen).
 */
@RestController
@RequestMapping("/api/v1/rutas")
@RequiredArgsConstructor
@Validated
public class RutaController {

    private final PlanificadorService planificadorService;

    @GetMapping("/buscar")
    public RutaBusquedaDTO buscarRutas(
            @RequestParam @NotBlank @Pattern(regexp = ParadaController.ID) String origen,
            @RequestParam @NotBlank @Pattern(regexp = ParadaController.ID) String destino,
            @RequestParam(defaultValue = "false") boolean soloPmr) {
        return planificadorService.buscarRutas(origen, destino, soloPmr);
    }

    @PostMapping("/estado-habituales")
    public List<EstadoResponse> obtenerEstadoHabituales(@RequestBody ConsultaRequest request) {
        return planificadorService.evaluarRutasHabituales(request != null ? request.trayectos() : List.of());
    }
}
