package com.bypass.backend.vehiculos;

import com.bypass.backend.horario.GeometriaService;
import com.bypass.backend.horario.HorarioDia;
import com.bypass.backend.horario.HorarioService;
import com.bypass.backend.horario.Red;
import com.bypass.backend.tiemporeal.EstadoTiempoReal;
import com.bypass.backend.vehiculos.VehiculosDTOs.ParadaDTO;
import com.bypass.backend.vehiculos.VehiculosDTOs.VehiculoDTO;
import com.bypass.backend.vehiculos.VehiculosDTOs.VehiculosDTO;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Trenes y metros circulando ahora mismo, para pintarlos en el mapa.
 * La posición sale del horario y, en Cercanías, se corrige con el retraso en vivo de Renfe.
 * Cada vehículo trae sus próximas paradas con hora: el mapa lo mueve solo entre consultas.
 */
@Service
public class VehiculosService {

    /** Paradas que se mandan por vehículo (la actual y las siguientes). */
    static final int PARADAS_POR_VEHICULO = 4;
    static final int MAX_VEHICULOS = 400;

    private final HorarioService horarios;
    private final GeometriaService geometria;
    private final EstadoTiempoReal tiempoReal;

    public VehiculosService(HorarioService horarios, GeometriaService geometria, EstadoTiempoReal tiempoReal) {
        this.horarios = horarios;
        this.geometria = geometria;
        this.tiempoReal = tiempoReal;
    }

    public record Recuadro(double oeste, double sur, double este, double norte) {
        boolean contiene(double lat, double lon) {
            return lat >= sur && lat <= norte && lon >= oeste && lon <= este;
        }
    }

    public VehiculosDTO enCirculacion(Recuadro recuadro) {
        ZonedDateTime ahora = horarios.ahora();
        LocalDate hoy = ahora.toLocalDate();
        int t = ahora.toLocalTime().toSecondOfDay();
        List<VehiculoDTO> res = new ArrayList<>();
        int total = 0;

        // Los viajes de después de medianoche son del día de servicio anterior (25:10…)
        total += anadir(horarios.horario(hoy), t, recuadro, res);
        if (t < 4 * 3600) total += anadir(horarios.horario(hoy.minusDays(1)), t + 86400, recuadro, res);

        return new VehiculosDTO(ahora.toEpochSecond(), total, res);
    }

    private int anadir(HorarioDia h, int t, Recuadro recuadro, List<VehiculoDTO> res) {
        Red red = h.red;
        long medianoche = h.fecha.atStartOfDay(horarios.zona()).toEpochSecond();
        List<EnCirculacion.Posicion> posiciones = EnCirculacion.en(h, t, id -> {
            EstadoTiempoReal.ViajeEnVivo v = tiempoReal.viaje(id);
            if (v != null && v.cancelado()) return EnCirculacion.SUPRIMIDO;
            return v != null ? v.retrasoSeg() : 0;
        });

        for (EnCirculacion.Posicion pos : posiciones) {
            if (res.size() >= MAX_VEHICULOS) break;
            int[] paradas = h.patronParadas[pos.patron()];
            int n = paradas.length;
            int a = paradas[pos.parada()];
            int b = paradas[pos.parada() + 1];
            if (recuadro != null && !recuadro.contiene(red.lat[a], red.lon[a]) && !recuadro.contiene(red.lat[b], red.lon[b])) {
                continue;
            }
            String tripId = h.viajeIdGtfs[pos.viaje()];
            EstadoTiempoReal.ViajeEnVivo vivo = tiempoReal.viaje(tripId);
            Red.LineaInfo li = red.linea[h.viajeLinea[pos.viaje()]];

            int desde = pos.parada();
            int hasta = Math.min(n - 1, desde + PARADAS_POR_VEHICULO - 1);
            int base = pos.k() * n;
            List<ParadaDTO> ps = new ArrayList<>();
            List<List<double[]>> trazos = new ArrayList<>();
            for (int i = desde; i <= hasta; i++) {
                int s = paradas[i];
                int r = vivo != null ? Math.max(0, vivo.retrasoEn(red.paradaId[s])) : pos.retrasoSeg();
                ps.add(new ParadaDTO(red.paradaNombre[s], r5(red.lat[s]), r5(red.lon[s]),
                        medianoche + h.patronLlegada[pos.patron()][base + i] + r,
                        medianoche + h.patronSalida[pos.patron()][base + i] + r));
                if (i < hasta) trazos.add(geometria.tramo(h, pos.viaje(), pos.patron(), i, i + 1));
            }
            String fuente = vivo != null ? "TIEMPO_REAL" : h.viajeIntervalo[pos.viaje()] > 0 ? "FRECUENCIA" : "PROGRAMADO";
            res.add(new VehiculoDTO(tripId + "@" + h.fecha, li.id(), li.codigo(), li.color(), li.colorTexto(),
                    li.modo(), h.viajeDestino[pos.viaje()], fuente, pos.retrasoSeg(), ps, trazos));
        }
        return posiciones.size();
    }

    private static double r5(double v) {
        return Math.round(v * 1e5) / 1e5;
    }
}
