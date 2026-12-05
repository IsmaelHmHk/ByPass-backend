package com.bypass.backend.controller;

import com.bypass.backend.dto.EstacionDetalleDTO;
import com.bypass.backend.dto.EstacionParadaDTO;
import com.bypass.backend.dto.LineaDTO;
import com.bypass.backend.repository.EstacionRepository;
import com.bypass.backend.repository.LineaEstacionRepository;
import com.bypass.backend.repository.LineaRepository;
import com.bypass.backend.service.EstacionDetalleService;
import com.bypass.backend.paradas.ParadasService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/catalogo")
@RequiredArgsConstructor
public class CatalogoController {

    private final EstacionDetalleService estacionDetalleService;
    private final LineaRepository lineaRepo;
    private final EstacionRepository estacionRepo;
    private final LineaEstacionRepository lineaEstacionRepo;
    private final ParadasService paradasService;

    @GetMapping("/lineas")
    public ResponseEntity<List<LineaDTO>> listarLineas() {
        List<LineaDTO> lineas = lineaRepo.findAll().stream()
                .map(l -> new LineaDTO(l.getIdLinea(), l.getCodigoCorto(), l.getNombreLargo(), l.getColorHex()))
                .toList();
        return ResponseEntity.ok(lineas);
    }

    @GetMapping("/lineas/{idLinea}/estaciones")
    public ResponseEntity<List<EstacionParadaDTO>> listarEstacionesDeLinea(@PathVariable String idLinea) {
        if (!lineaRepo.existsById(idLinea)) {
            return ResponseEntity.notFound().build();
        }
        List<EstacionParadaDTO> paradas = lineaEstacionRepo.findRecorridoPorLinea(idLinea).stream()
                .map(le -> new EstacionParadaDTO(
                        le.getEstacion().getIdEstacion(),
                        le.getEstacion().getNombre(),
                        le.getOrdenParada(),
                        le.getTiempoSiguienteMin(),
                        le.getEstacion().getLatitud(),
                        le.getEstacion().getLongitud(),
                        le.getEstacion().getTieneEnlaceMetro(),
                        le.getEstacion().getTieneEnlaceBus()
                ))
                .toList();
        return ResponseEntity.ok(paradas);
    }

    @GetMapping("/estaciones")
    public ResponseEntity<List<EstacionParadaDTO>> listarTodasEstacionesMadrid() {
        List<EstacionParadaDTO> estaciones = estacionRepo.findByNucleoOrderByNombreAsc("MADRID").stream()
                .map(e -> new EstacionParadaDTO(
                        e.getIdEstacion(),
                        e.getNombre(),
                        null,
                        null,
                        e.getLatitud(),
                        e.getLongitud(),
                        e.getTieneEnlaceMetro(),
                        e.getTieneEnlaceBus()
                ))
                .toList();
        return ResponseEntity.ok(estaciones);
    }
    @GetMapping("/estaciones/{idEstacion}/detalle")
    public EstacionDetalleDTO obtenerDetalleEstacion(@PathVariable String idEstacion) {
        return estacionDetalleService.obtenerDetalle(idEstacion);
    }

    /** Compatibilidad: mismo formato de siempre, calculado con el índice espacial en memoria. */
    @GetMapping("/cercanas")
    public ResponseEntity<?> obtenerParadasCercanas(
            @RequestParam double lat,
            @RequestParam double lon,
            @RequestParam(defaultValue = "2000") double radioMetros) {

        var cercanas = paradasService.cercanas(lat, lon, radioMetros, 5, true).stream()
                .map(sitio -> {
                    Map<String, Object> dto = new LinkedHashMap<>();
                    dto.put("idEstacion", sitio.idParada());
                    dto.put("codigoParada", sitio.codigo() != null ? sitio.codigo() : sitio.idParada());
                    dto.put("nombre", sitio.nombre());
                    dto.put("latitud", sitio.latitud());
                    dto.put("longitud", sitio.longitud());
                    dto.put("accesiblePmr", true);
                    dto.put("distanciaMetros", sitio.distanciaMetros());
                    dto.put("minutosCaminando", sitio.minutosAndando());
                    dto.put("lineas", sitio.lineas().stream().map(l -> l.codigo()).distinct().toList());
                    dto.put("proximasSalidas", sitio.proximas().stream().limit(3)
                            .map(l -> new com.bypass.backend.dto.SalidaDTO(l.linea(), l.destino(), l.minutos(), l.hora(),
                                    "TIEMPO_REAL".equals(l.fuente()) ? "EN_VIVO" : "TEORICO",
                                    "RETRASADO".equals(l.estado()) ? "RETRASADO" : "NORMAL"))
                            .toList());
                    return dto;
                })
                .toList();

        return ResponseEntity.ok(cercanas);
    }
}
