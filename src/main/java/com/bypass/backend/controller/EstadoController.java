package com.bypass.backend.controller;

import com.bypass.backend.horario.HorarioService;
import com.bypass.backend.tiemporeal.EstadoTiempoReal;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Salud de los datos: qué horarios hay cargados, si están caducados y cuándo llegó el último dato en vivo. */
@RestController
@RequestMapping("/api/v1/estado")
@RequiredArgsConstructor
public class EstadoController {

    private final HorarioService horarios;
    private final EstadoTiempoReal tiempoReal;

    public record EstadoDTO(String horaServidor, List<HorarioService.EstadoFeed> horarios,
                            String tiempoRealUltimaSincronizacion, int viajesConTiempoReal) {}

    @GetMapping
    public EstadoDTO estado() {
        return new EstadoDTO(horarios.ahora().toString(), horarios.estadoFeeds(),
                tiempoReal.ultimaSincronizacion() != null ? tiempoReal.ultimaSincronizacion().toString() : null,
                tiempoReal.viajesConDatos());
    }
}
