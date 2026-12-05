package com.bypass.backend.controller;

import com.bypass.backend.service.GtfsStaticImporterService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/gtfs")
@RequiredArgsConstructor
public class AdminGtfsController {

    private final GtfsStaticImporterService importerService;

    @PostMapping(value = "/importar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> importarZipGtfs(
            @RequestParam("file") MultipartFile file,
            @RequestParam(defaultValue = "madrid_renfe_") String prefijo,
            @RequestParam(defaultValue = "RENFE_CERCANIAS") String operador,
            @RequestParam(defaultValue = "MADRID") String nucleo,
            @RequestParam(required = false) String filtroRoutePrefix) throws Exception {

        if (file.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "El archivo ZIP GTFS está vacío"));
        }

        Map<String, Integer> resumen = importerService.importarStopsYRoutes(
                file.getInputStream(),
                prefijo,
                operador,
                nucleo,
                filtroPorDefecto(prefijo, filtroRoutePrefix)
        );
        return ResponseEntity.ok(resumen);
    }

    @PostMapping(value = "/horarios", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> importarHorariosGtfs(
            @RequestParam("file") MultipartFile file,
            @RequestParam(defaultValue = "madrid_renfe_") String prefijo,
            @RequestParam(required = false) String filtroRoutePrefix) throws Exception {

        if (file.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "El archivo ZIP GTFS está vacío"));
        }

        Map<String, Integer> resumen = importerService.importarHorarios(
                file.getInputStream(),
                prefijo,
                filtroPorDefecto(prefijo, filtroRoutePrefix)
        );
        return ResponseEntity.ok(resumen);
    }

    /**
     * Filtro de route_id. Si no se manda: "10" para Renfe (el GTFS de Renfe trae toda España y
     * el núcleo de Madrid empieza por 10) y ninguno para el resto. Vacío = sin filtro.
     */
    static String filtroPorDefecto(String prefijo, String filtro) {
        if (filtro != null) return filtro.isBlank() ? null : filtro.trim();
        return prefijo != null && prefijo.contains("renfe") ? "10" : null;
    }
}