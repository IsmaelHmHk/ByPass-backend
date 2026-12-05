package com.bypass.backend.controller;

import com.bypass.backend.paradas.LineasService;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/lineas")
@RequiredArgsConstructor
@Validated
public class LineaController {

    private final LineasService lineasService;

    /** Todas las líneas, agrupadas por línea comercial. Filtro opcional: modo=METRO, CERCANIAS... */
    @GetMapping
    public List<LineasService.LineaResumenDTO> listar(@RequestParam(required = false) String modo) {
        return lineasService.listar(modo);
    }

    /** Recorrido de la línea (por sentido), color y avisos activos. */
    @GetMapping("/{idLinea}")
    public LineasService.LineaDetalleDTO detalle(@PathVariable @Pattern(regexp = ParadaController.ID) String idLinea) {
        return lineasService.detalle(idLinea);
    }
}
