package com.bypass.backend.service;

import com.bypass.backend.dto.RutaBusquedaDTO;
import com.bypass.backend.dto.RutaBusquedaDTO.EstacionRef;
import com.bypass.backend.dto.RutaBusquedaDTO.RutaOpcionDTO;
import com.bypass.backend.dto.RutaBusquedaDTO.TramoRutaDTO;
import com.bypass.backend.dto.RutaHabitualEstadoDTO.EstadoResponse;
import com.bypass.backend.dto.RutaHabitualEstadoDTO.TrayectoItem;
import com.bypass.backend.planificador.ViajeDTOs.ItinerarioDTO;
import com.bypass.backend.planificador.ViajeDTOs.TramoDTO;
import com.bypass.backend.planificador.ViajeDTOs.ViajesRespuestaDTO;
import com.bypass.backend.planificador.ViajesService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Compatibilidad con /api/v1/rutas/buscar y /rutas/estado-habituales.
 * Toda la lógica está en {@link ViajesService}; aquí solo se adapta al formato antiguo.
 */
@Service
@RequiredArgsConstructor
public class PlanificadorService {

    private final ViajesService viajesService;

    public RutaBusquedaDTO buscarRutas(String idOrigen, String idDestino, boolean soloPmr) {
        ViajesRespuestaDTO r = viajesService.planificar(idOrigen, idDestino, null, null, soloPmr, null);
        List<ItinerarioDTO> its = r.itinerarios().stream()
                .filter(i -> !i.etiquetas().contains("A_PIE"))
                .toList();
        EstacionRef origen = new EstacionRef(r.origen().idParada(), r.origen().nombre());
        EstacionRef destino = new EstacionRef(r.destino().idParada(), r.destino().nombre());
        if (its.isEmpty()) {
            return new RutaBusquedaDTO(origen, destino, false, null, null, List.of());
        }
        ItinerarioDTO mejor = its.get(0);
        List<RutaOpcionDTO> alternativas = new ArrayList<>();
        for (int i = 1; i < its.size(); i++) {
            alternativas.add(opcion(its.get(i), its.get(i).duracionMin() - mejor.duracionMin(), false));
        }
        return new RutaBusquedaDTO(origen, destino, r.hayBypass(), r.mensajeBypass(),
                opcion(mejor, 0, r.hayBypass()), alternativas);
    }

    public List<EstadoResponse> evaluarRutasHabituales(List<TrayectoItem> trayectos) {
        if (trayectos == null || trayectos.isEmpty()) return List.of();
        List<EstadoResponse> salida = new ArrayList<>();
        for (TrayectoItem item : trayectos.stream().limit(20).toList()) {
            try {
                RutaBusquedaDTO res = buscarRutas(item.origen(), item.destino(), false);
                if (res.rutaRecomendada() == null) continue;
                int actual = res.rutaRecomendada().duracionTotalMin();
                int normal = res.alternativas().stream()
                        .mapToInt(RutaOpcionDTO::duracionTotalMin)
                        .min().orElse(actual);
                salida.add(new EstadoResponse(item.id(), res.origen().nombre(), res.destino().nombre(),
                        res.hayAlertaBypass() ? "ALTERADO" : "NORMAL",
                        Math.min(normal, actual), actual, res.hayAlertaBypass(), res.mensajeBypass()));
            } catch (Exception ignored) {
                // Una ruta guardada con una parada que ya no existe no rompe el resto
            }
        }
        return salida;
    }

    private static RutaOpcionDTO opcion(ItinerarioDTO it, int diferencia, boolean bypass) {
        List<TramoRutaDTO> tramos = new ArrayList<>();
        int orden = 1;
        for (TramoDTO t : it.tramos()) {
            boolean pie = "A_PIE".equals(t.tipo());
            tramos.add(new TramoRutaDTO(orden++,
                    pie ? "TRANSBORDO_PIE" : "TRANSPORTE",
                    pie ? "A_PIE" : t.operador(),
                    pie ? "PIE" : t.linea(),
                    t.desde().nombre(), t.hasta().nombre(),
                    t.duracionMin(), t.esperaMin(),
                    pie ? "ESTIMADO" : t.fuente(),
                    "GRAVE".equals(t.estadoLinea()) ? "INCIDENCIA_GRAVE"
                            : "RETRASOS".equals(t.estadoLinea()) ? "RETRASOS" : "NORMAL",
                    it.accesiblePmr(), t.paradasIntermedias()));
        }
        String etiqueta = it.etiquetas().contains("AFECTADA_INCIDENCIA") ? "AFECTADA_INCIDENCIA"
                : bypass ? "RECOMENDADA_BYPASS"
                : it.etiquetas().contains("RECOMENDADA") ? "RECOMENDADA" : "ALTERNATIVA";
        return new RutaOpcionDTO(it.id(), etiqueta, it.duracionMin(), it.llegada(), it.transbordos(),
                it.accesiblePmr(), it.fiabilidad(), diferencia, it.resumen(), tramos);
    }
}
