package com.bypass.backend.paradas;

import com.bypass.backend.avisos.AvisosService;
import com.bypass.backend.historial.HistorialRetrasos;
import com.bypass.backend.horario.GeometriaService;
import com.bypass.backend.horario.HorarioDia;
import com.bypass.backend.horario.HorarioService;
import com.bypass.backend.horario.Red;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

/**
 * Líneas "comerciales": en el GTFS de Renfe la C4 aparece como varias rutas (una por
 * sentido o variante); aquí se presentan juntas como una sola línea.
 */
@Service
@RequiredArgsConstructor
public class LineasService {

    private final HorarioService horarios;
    private final AvisosService avisos;
    private final GeometriaService geometria;
    private final HistorialRetrasos historial;

    public record LineaResumenDTO(String idLinea, String codigo, String nombre, String modo, String operador,
                                  String color, String colorTexto, List<String> idsGtfs, String estado) {}

    public record ParadaRecorridoDTO(String idParada, String nombre, double latitud, double longitud) {}

    /** @param geometria trazado [lon, lat] para pintar la línea en el mapa */
    public record RecorridoDTO(String idLinea, String destino, List<ParadaRecorridoDTO> paradas, List<double[]> geometria) {}

    public record LineaDetalleDTO(LineaResumenDTO linea, List<RecorridoDTO> recorridos,
                                  List<AvisosService.Aviso> avisos, HistorialRetrasos.PuntualidadDTO puntualidad) {}

    public List<LineaResumenDTO> listar(String modo) {
        Red red = horarios.red();
        Map<String, AvisosService.Aviso> peor = avisos.peorPorLinea();
        Map<String, List<Red.LineaInfo>> grupos = agrupar(red);
        return grupos.values().stream()
                .filter(g -> modo == null || modo.isBlank() || g.get(0).modo().equalsIgnoreCase(modo))
                .map(g -> resumen(g, peor))
                .sorted(Comparator.comparing(LineaResumenDTO::modo)
                        .thenComparing(l -> String.format("%6s", l.codigo())))
                .toList();
    }

    public LineaDetalleDTO detalle(String idLinea) {
        Red red = horarios.red();
        Integer idx = red.linea(idLinea);
        if (idx == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Línea no encontrada: " + idLinea);
        Red.LineaInfo base = red.linea[idx];
        List<Red.LineaInfo> grupo = agrupar(red).get(clave(base));
        Set<Integer> indices = new HashSet<>();
        for (Red.LineaInfo li : grupo) indices.add(red.linea(li.id()));

        // Recorrido: el patrón más largo de cada destino que circula hoy
        HorarioDia hoy = horarios.horario(horarios.ahora().toLocalDate());
        Map<String, Integer> mejorPorDestino = new LinkedHashMap<>();
        for (int p = 0; p < hoy.numPatrones; p++) {
            if (!indices.contains(hoy.patronLinea[p])) continue;
            String destino = hoy.viajeDestino[hoy.patronViajes[p][0]];
            mejorPorDestino.merge(destino, p,
                    (a, b) -> hoy.patronParadas[a].length >= hoy.patronParadas[b].length ? a : b);
        }
        List<RecorridoDTO> recorridos = new ArrayList<>();
        for (var e : mejorPorDestino.entrySet()) {
            int p = e.getValue();
            List<ParadaRecorridoDTO> paradas = new ArrayList<>();
            for (int s : hoy.patronParadas[p]) {
                paradas.add(new ParadaRecorridoDTO(red.paradaId[s], red.paradaNombre[s], red.lat[s], red.lon[s]));
            }
            recorridos.add(new RecorridoDTO(red.lineaId[hoy.patronLinea[p]], e.getKey(), paradas, geometria.patron(hoy, p)));
        }
        recorridos.sort(Comparator.comparingInt((RecorridoDTO r) -> -r.paradas().size()));

        return new LineaDetalleDTO(resumen(grupo, avisos.peorPorLinea()), recorridos,
                avisos.deLinea(base.operador(), base.codigo()), puntualidadDe(base));
    }

    /** Puntualidad histórica de la línea; null si no hay tiempo real que la alimente. */
    public HistorialRetrasos.PuntualidadDTO puntualidad(String idLinea) {
        Red red = horarios.red();
        Integer idx = red.linea(idLinea);
        if (idx == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Línea no encontrada: " + idLinea);
        return historial.puntualidad(AvisosService.claveFamilia(red.linea[idx].operador(), red.linea[idx].codigo()));
    }

    private HistorialRetrasos.PuntualidadDTO puntualidadDe(Red.LineaInfo li) {
        HistorialRetrasos.PuntualidadDTO p = historial.puntualidad(AvisosService.claveFamilia(li.operador(), li.codigo()));
        return p.viajes() == 0 ? null : p;
    }

    private static Map<String, List<Red.LineaInfo>> agrupar(Red red) {
        Map<String, List<Red.LineaInfo>> grupos = new LinkedHashMap<>();
        for (Red.LineaInfo li : red.linea) grupos.computeIfAbsent(clave(li), k -> new ArrayList<>()).add(li);
        return grupos;
    }

    private static String clave(Red.LineaInfo li) {
        return AvisosService.claveLinea(li.operador(), li.codigo());
    }

    private static LineaResumenDTO resumen(List<Red.LineaInfo> grupo, Map<String, AvisosService.Aviso> peor) {
        Red.LineaInfo li = grupo.get(0);
        // El nombre más largo suele ser el recorrido completo ("Parla - Chamartín - Alcobendas")
        String nombre = grupo.stream().map(Red.LineaInfo::nombre)
                .max(Comparator.comparingInt(String::length)).orElse(li.nombre());
        AvisosService.Aviso aviso = peor.get(AvisosService.claveFamilia(li.operador(), li.codigo()));
        return new LineaResumenDTO(li.id(), li.codigo(), nombre, li.modo(), li.operador(), li.color(),
                li.colorTexto(), grupo.stream().map(Red.LineaInfo::id).toList(),
                aviso != null ? aviso.gravedad().name() : "NORMAL");
    }
}
