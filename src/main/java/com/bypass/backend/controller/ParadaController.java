package com.bypass.backend.controller;

import com.bypass.backend.llegadas.LlegadasService;
import com.bypass.backend.llegadas.PanelLlegadasDTO;
import com.bypass.backend.paradas.ParadasService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/paradas")
@RequiredArgsConstructor
@Validated
public class ParadaController {

    static final String ID = "^[A-Za-z0-9_.:\\-]{1,64}$";

    private final ParadasService paradasService;
    private final LlegadasService llegadasService;

    /** "¿Qué tengo cerca?": sitios ordenados por distancia, con sus líneas y próximas salidas. */
    @GetMapping("/cercanas")
    public List<ParadasService.SitioDTO> cercanas(
            @RequestParam @Min(-90) @Max(90) double lat,
            @RequestParam @Min(-180) @Max(180) double lon,
            @RequestParam(defaultValue = "800") @Min(50) @Max(5000) double radio,
            @RequestParam(defaultValue = "10") @Min(1) @Max(50) int limite,
            @RequestParam(defaultValue = "true") boolean llegadas) {
        return paradasService.cercanas(lat, lon, radio, limite, llegadas);
    }

    /** Paradas visibles en un recuadro del mapa (una por sitio). */
    @GetMapping("/en-zona")
    public List<ParadasService.PuntoMapaDTO> enZona(
            @RequestParam @Min(-90) @Max(90) double minLat,
            @RequestParam @Min(-180) @Max(180) double minLon,
            @RequestParam @Min(-90) @Max(90) double maxLat,
            @RequestParam @Min(-180) @Max(180) double maxLon,
            @RequestParam(defaultValue = "400") @Min(1) @Max(1500) int limite) {
        return paradasService.enZona(minLat, minLon, maxLat, maxLon, limite);
    }

    @GetMapping("/{idParada}")
    public ParadasService.FichaParadaDTO ficha(@PathVariable @Pattern(regexp = ID) String idParada) {
        return paradasService.ficha(idParada);
    }

    /**
     * Panel de llegadas en tiempo real. {@code agrupar=true} (por defecto) incluye todas las
     * paradas del mismo sitio; {@code linea} filtra por código ("C4", "79", "1").
     */
    @GetMapping("/{idParada}/llegadas")
    public PanelLlegadasDTO llegadas(
            @PathVariable @Pattern(regexp = ID) String idParada,
            @RequestParam(required = false) @Pattern(regexp = "^[A-Za-z0-9 \\-]{1,10}$") String linea,
            @RequestParam(defaultValue = "true") boolean agrupar,
            @RequestParam(defaultValue = "15") @Min(1) @Max(60) int limite) {
        return llegadasService.panel(idParada, agrupar, linea, limite);
    }
}
