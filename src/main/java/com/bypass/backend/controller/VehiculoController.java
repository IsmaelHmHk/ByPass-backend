package com.bypass.backend.controller;

import com.bypass.backend.vehiculos.VehiculosDTOs.VehiculosDTO;
import com.bypass.backend.vehiculos.VehiculosService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;

/**
 * Trenes y metros en circulación ahora mismo.
 * <pre>
 * GET /api/v1/vehiculos?zona=-3.75,40.38,-3.65,40.45   (oeste,sur,este,norte)
 * </pre>
 */
@RestController
@RequestMapping("/api/v1/vehiculos")
@RequiredArgsConstructor
@Validated
public class VehiculoController {

    private final VehiculosService vehiculos;

    @GetMapping
    public ResponseEntity<VehiculosDTO> enCirculacion(@RequestParam(required = false) String zona) {
        VehiculosService.Recuadro r = null;
        if (zona != null && !zona.isBlank()) {
            String[] p = zona.split(",");
            if (p.length != 4) throw new IllegalArgumentException("zona debe ser oeste,sur,este,norte");
            double oeste = Double.parseDouble(p[0].trim()), sur = Double.parseDouble(p[1].trim());
            double este = Double.parseDouble(p[2].trim()), norte = Double.parseDouble(p[3].trim());
            if (este < oeste || norte < sur) throw new IllegalArgumentException("zona al revés");
            r = new VehiculosService.Recuadro(oeste, sur, este, norte);
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofSeconds(5)).cachePublic())
                .body(vehiculos.enCirculacion(r));
    }
}
