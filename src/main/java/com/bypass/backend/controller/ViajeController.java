package com.bypass.backend.controller;

import com.bypass.backend.planificador.ViajeDTOs.ViajesRespuestaDTO;
import com.bypass.backend.planificador.ViajesService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * "Quiero ir de aquí a aquí".
 * <pre>
 * GET /api/v1/viajes?desde=40.4169,-3.7035&hasta=madrid_renfe_17000
 * GET /api/v1/viajes?desde=madrid_metro_par_4_12&hasta=40.44,-3.69&hora=08:15
 * </pre>
 */
@RestController
@RequestMapping("/api/v1/viajes")
@RequiredArgsConstructor
@Validated
public class ViajeController {

    private static final String PUNTO = "^(-?\\d{1,3}(\\.\\d+)?,\\s*-?\\d{1,3}(\\.\\d+)?|[A-Za-z0-9_.:\\-]{1,64})$";

    private final ViajesService viajesService;

    @GetMapping
    public ViajesRespuestaDTO planificar(
            @RequestParam @Pattern(regexp = PUNTO) String desde,
            @RequestParam @Pattern(regexp = PUNTO) String hasta,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fecha,
            @RequestParam(required = false) @DateTimeFormat(pattern = "HH:mm") LocalTime hora,
            @RequestParam(defaultValue = "false") boolean soloAccesible,
            @RequestParam(required = false) @Min(0) @Max(4) Integer maxTransbordos) {
        return viajesService.planificar(desde, hasta, fecha, hora, soloAccesible, maxTransbordos);
    }
}
