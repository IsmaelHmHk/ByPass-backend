package com.bypass.backend.controller;

import com.bypass.backend.avisos.AvisosService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Avisos activos (oficiales y de la comunidad). */
@RestController
@RequestMapping("/api/v1/avisos")
@RequiredArgsConstructor
public class AvisoController {

    private final AvisosService avisosService;

    @GetMapping
    public List<AvisosService.Aviso> activos(@RequestParam(required = false) String linea,
                                             @RequestParam(required = false) String operador) {
        return avisosService.activos().stream()
                .filter(a -> linea == null || (a.linea() != null
                        && a.linea().replace("-", "").equalsIgnoreCase(linea.replace("-", ""))))
                .filter(a -> operador == null || operador.equalsIgnoreCase(a.operador()))
                .toList();
    }
}
