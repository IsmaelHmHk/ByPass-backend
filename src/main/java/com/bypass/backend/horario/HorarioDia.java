package com.bypass.backend.horario;

import java.time.LocalDate;
import java.util.*;

/**
 * Todos los viajes que circulan en un día de servicio, en memoria.
 * <p>
 * Las horas son segundos desde la medianoche del día de servicio, así que pueden
 * pasar de 86400 (un tren de las 00:30 del día siguiente aparece como 24:30).
 * <p>
 * Los viajes con la misma secuencia de paradas se agrupan en "patrones" (lo que
 * necesita el algoritmo RAPTOR). Dentro de un patrón los viajes están ordenados y
 * ninguno adelanta a otro.
 */
public final class HorarioDia {

    public final LocalDate fecha;
    public final Red red;

    // ---- Viajes (instancias concretas: un viaje por frecuencia genera varias) ----
    public final int numViajes;
    public final String[] viajeIdGtfs;
    public final int[] viajeLinea;
    public final String[] viajeDestino;
    /** Intervalo en segundos si el viaje sale de frequencies.txt (Metro); 0 si tiene horario fijo. */
    public final int[] viajeIntervalo;
    public final int[] viajePatron;

    // ---- Patrones ----
    public final int numPatrones;
    public final int[][] patronParadas;
    /** Viajes del patrón ordenados por hora de salida. */
    public final int[][] patronViajes;
    /** patronLlegada[p][v * nParadas + i]: llegada del viaje v-ésimo del patrón p a su parada i. */
    public final int[][] patronLlegada;
    public final int[][] patronSalida;
    public final int[] patronLinea;

    // ---- Por parada ----
    public final int[][] paradaPatrones;
    public final int[][] paradaPosEnPatron;
    /** Salidas desde cada parada, ordenadas por hora. */
    public final int[][] salidaHora;
    public final int[][] salidaViaje;
    public final int[][] salidaPos;
    /** Líneas (índices de Red.linea) que paran en cada parada este día. */
    public final int[][] paradaLineas;

    /** Un viaje tal y como sale del GTFS (o de expandir una frecuencia). */
    public record ViajeInput(String idGtfs, int linea, String destino, int[] paradas,
                             int[] llegadas, int[] salidas, int intervalo) {}

    public HorarioDia(LocalDate fecha, Red red, List<ViajeInput> viajes) {
        this.fecha = fecha;
        this.red = red;

        // 1. Agrupar por secuencia de paradas y ordenar por hora de salida
        Map<String, List<Integer>> porSecuencia = new LinkedHashMap<>();
        for (int v = 0; v < viajes.size(); v++) {
            porSecuencia.computeIfAbsent(viajes.get(v).linea() + "|" + Arrays.toString(viajes.get(v).paradas()),
                    k -> new ArrayList<>()).add(v);
        }

        List<List<Integer>> patrones = new ArrayList<>();
        for (List<Integer> grupo : porSecuencia.values()) {
            grupo.sort(Comparator.comparingInt(v -> viajes.get(v).salidas()[0]));
            // 2. Partir el grupo si algún viaje adelanta a otro (RAPTOR lo necesita)
            List<List<Integer>> sub = new ArrayList<>();
            for (int v : grupo) {
                List<Integer> destino = null;
                for (List<Integer> s : sub) {
                    if (noAdelanta(viajes.get(s.get(s.size() - 1)), viajes.get(v))) {
                        destino = s;
                        break;
                    }
                }
                if (destino == null) {
                    destino = new ArrayList<>();
                    sub.add(destino);
                }
                destino.add(v);
            }
            patrones.addAll(sub);
        }

        numViajes = viajes.size();
        viajeIdGtfs = new String[numViajes];
        viajeLinea = new int[numViajes];
        viajeDestino = new String[numViajes];
        viajeIntervalo = new int[numViajes];
        viajePatron = new int[numViajes];
        for (int v = 0; v < numViajes; v++) {
            ViajeInput vi = viajes.get(v);
            viajeIdGtfs[v] = vi.idGtfs();
            viajeLinea[v] = vi.linea();
            viajeDestino[v] = vi.destino();
            viajeIntervalo[v] = vi.intervalo();
        }

        numPatrones = patrones.size();
        patronParadas = new int[numPatrones][];
        patronViajes = new int[numPatrones][];
        patronLlegada = new int[numPatrones][];
        patronSalida = new int[numPatrones][];
        patronLinea = new int[numPatrones];

        List<List<int[]>> porParada = new ArrayList<>(red.numParadas);
        List<List<int[]>> salidas = new ArrayList<>(red.numParadas);
        for (int s = 0; s < red.numParadas; s++) {
            porParada.add(new ArrayList<>(2));
            salidas.add(new ArrayList<>());
        }

        for (int p = 0; p < numPatrones; p++) {
            List<Integer> vs = patrones.get(p);
            ViajeInput primero = viajes.get(vs.get(0));
            int n = primero.paradas().length;
            patronParadas[p] = primero.paradas();
            patronLinea[p] = primero.linea();
            patronViajes[p] = vs.stream().mapToInt(Integer::intValue).toArray();
            patronLlegada[p] = new int[vs.size() * n];
            patronSalida[p] = new int[vs.size() * n];
            for (int k = 0; k < vs.size(); k++) {
                ViajeInput vi = viajes.get(vs.get(k));
                viajePatron[vs.get(k)] = p;
                System.arraycopy(vi.llegadas(), 0, patronLlegada[p], k * n, n);
                System.arraycopy(vi.salidas(), 0, patronSalida[p], k * n, n);
                // La última parada no es una salida (el tren termina ahí)
                for (int i = 0; i < n - 1; i++) {
                    salidas.get(vi.paradas()[i]).add(new int[]{vi.salidas()[i], vs.get(k), i});
                }
            }
            for (int i = 0; i < n; i++) {
                porParada.get(primero.paradas()[i]).add(new int[]{p, i});
            }
        }

        paradaPatrones = new int[red.numParadas][];
        paradaPosEnPatron = new int[red.numParadas][];
        salidaHora = new int[red.numParadas][];
        salidaViaje = new int[red.numParadas][];
        salidaPos = new int[red.numParadas][];
        paradaLineas = new int[red.numParadas][];
        for (int s = 0; s < red.numParadas; s++) {
            List<int[]> pp = porParada.get(s);
            paradaPatrones[s] = new int[pp.size()];
            paradaPosEnPatron[s] = new int[pp.size()];
            for (int k = 0; k < pp.size(); k++) {
                paradaPatrones[s][k] = pp.get(k)[0];
                paradaPosEnPatron[s][k] = pp.get(k)[1];
            }
            final int[] patronLineaFinal = patronLinea;
            paradaLineas[s] = pp.stream().mapToInt(x -> patronLineaFinal[x[0]]).distinct().toArray();
            List<int[]> sal = salidas.get(s);
            sal.sort(Comparator.comparingInt(a -> a[0]));
            salidaHora[s] = new int[sal.size()];
            salidaViaje[s] = new int[sal.size()];
            salidaPos[s] = new int[sal.size()];
            for (int k = 0; k < sal.size(); k++) {
                salidaHora[s][k] = sal.get(k)[0];
                salidaViaje[s][k] = sal.get(k)[1];
                salidaPos[s][k] = sal.get(k)[2];
            }
        }
    }

    private static boolean noAdelanta(ViajeInput antes, ViajeInput despues) {
        for (int i = 0; i < antes.salidas().length; i++) {
            if (despues.salidas()[i] < antes.salidas()[i] || despues.llegadas()[i] < antes.llegadas()[i]) {
                return false;
            }
        }
        return true;
    }

    /** Posición del viaje dentro de su patrón. */
    public int posicionEnPatron(int viaje) {
        int[] vs = patronViajes[viajePatron[viaje]];
        for (int k = 0; k < vs.length; k++) if (vs[k] == viaje) return k;
        return -1;
    }

    /** Primer índice de salidaHora[parada] con hora >= segundos. */
    public int primeraSalidaDesde(int parada, int segundos) {
        int[] h = salidaHora[parada];
        int lo = 0, hi = h.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (h[mid] < segundos) lo = mid + 1; else hi = mid;
        }
        return lo;
    }
}
