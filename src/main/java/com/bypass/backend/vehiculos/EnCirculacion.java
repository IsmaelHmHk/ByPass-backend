package com.bypass.backend.vehiculos;

import com.bypass.backend.horario.HorarioDia;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;

/**
 * Qué viajes están circulando en un instante y por dónde van, a partir del horario
 * (y del retraso en vivo, si lo hay). Sin dependencias: se prueba con un horario de juguete.
 */
public final class EnCirculacion {

    private EnCirculacion() {}

    /** Valor de retraso que marca un viaje suprimido: no se pinta. */
    public static final int SUPRIMIDO = Integer.MIN_VALUE;

    /**
     * Un viaje en marcha.
     *
     * @param viaje     índice del viaje en el horario
     * @param patron    su patrón
     * @param k         posición del viaje dentro del patrón
     * @param parada    posición (en el patrón) de la última parada por la que ha pasado o en la que está
     * @param retrasoSeg retraso aplicado (0 si va según horario)
     */
    public record Posicion(int viaje, int patron, int k, int parada, int retrasoSeg) {}

    /**
     * @param t        segundos desde la medianoche del día de servicio del horario
     * @param retraso  retraso en vivo de un viaje (por trip_id), en segundos; 0 si no se sabe,
     *                 {@link #SUPRIMIDO} si está cancelado
     */
    public static List<Posicion> en(HorarioDia h, int t, ToIntFunction<String> retraso) {
        List<Posicion> res = new ArrayList<>();
        for (int p = 0; p < h.numPatrones; p++) {
            int n = h.patronParadas[p].length;
            if (n < 2) continue;
            int[] llegada = h.patronLlegada[p];
            int[] salida = h.patronSalida[p];
            int[] viajes = h.patronViajes[p];
            // Margen de retraso: un tren puede ir hasta 1 h tarde
            for (int k = 0; k < viajes.length; k++) {
                int base = k * n;
                int inicio = salida[base];
                int fin = llegada[base + n - 1];
                if (t < inicio || t > fin + 3600) continue;
                int rv = retraso.applyAsInt(h.viajeIdGtfs[viajes[k]]);
                if (rv == SUPRIMIDO) continue;
                int r = Math.max(0, rv);
                int te = t - r; // hora "de horario" a la que corresponde ahora
                if (te < inicio || te >= fin) continue;
                int i = ultimaParada(salida, llegada, base, n, te);
                res.add(new Posicion(viajes[k], p, k, i, r));
            }
        }
        return res;
    }

    /** Última parada alcanzada a la hora {@code te}: la i con llegada[i] <= te, la mayor. */
    static int ultimaParada(int[] salida, int[] llegada, int base, int n, int te) {
        int lo = 0, hi = n - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (llegada[base + mid] <= te || (mid == 0 && salida[base] <= te)) lo = mid;
            else hi = mid - 1;
        }
        return Math.min(lo, n - 2);
    }
}
