package com.bypass.backend.controller;

import com.bypass.backend.paradas.ParadasService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

/** Buscador único: paradas (por nombre o número de poste) y líneas. */
@RestController
@RequestMapping("/api/v1/buscar")
@RequiredArgsConstructor
@Validated
public class BuscarController {

    private final ParadasService paradasService;

    @GetMapping
    public ParadasService.ResultadoBusquedaDTO buscar(
            @RequestParam @Size(min = 1, max = 80) String q,
            @RequestParam(defaultValue = "10") @Min(1) @Max(30) int limite) {
        return paradasService.buscar(q, limite);
    }
}
