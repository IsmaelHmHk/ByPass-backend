package com.bypass.backend.planificador;

import com.bypass.backend.horario.HorarioDia;

import java.util.*;

/**
 * Implementación de RAPTOR (Round-bAsed Public Transit Optimized Router, Delling et al. 2012).
 * <p>
 * Cada ronda añade un vehículo más al viaje: en la ronda 1 se calculan los sitios a los que
 * se llega con un solo tren/bus, en la 2 con un transbordo, etc. Así sale de forma natural
 * el conjunto de opciones "llegar antes" frente a "menos transbordos".
 * <p>
 * Es código puro, sin Spring ni BD, para poder probarlo con horarios inventados.
 */
public final class Raptor {

    static final int INF = Integer.MAX_VALUE / 4;
    /** Ventana hacia atrás para encontrar trenes retrasados que aún no han pasado. */
    private static final int VENTANA_RETRASO_SEG = 45 * 60;

    /** Ajustes de tiempo real y de avisos que se aplican durante la búsqueda. */
    public interface Ajustes {
        /** Retraso en segundos del viaje en la posición {@code pos} de su patrón. */
        default int retraso(int viaje, int pos) { return 0; }
        default boolean cancelado(int viaje) { return false; }
        /** Línea cerrada (incidencia grave): no se usa. */
        default boolean lineaBloqueada(int linea) { return false; }
        /** Segundos extra estimados al ir en esta línea (retrasos reportados sin dato en vivo). */
        default int penalizacionLinea(int linea) { return 0; }
        default boolean paradaPermitida(int parada) { return true; }

        Ajustes NINGUNO = new Ajustes() {};
    }

    /** Un tramo del viaje reconstruido. */
    public sealed interface Tramo permits Acceso, APie, EnVehiculo, Egreso {}

    public record Acceso(int parada, int segundos) implements Tramo {}

    public record APie(int desde, int hasta, int salida, int segundos) implements Tramo {}

    public record EnVehiculo(int patron, int posViaje, int viaje, int posSubida, int posBajada,
                             int salida, int llegada) implements Tramo {}

    public record Egreso(int parada, int segundos) implements Tramo {}

    public record Resultado(int llegada, int vehiculos, List<Tramo> tramos) {
        public int primeraSalidaEnVehiculo() {
            for (Tramo t : tramos) if (t instanceof EnVehiculo v) return v.salida();
            return -1;
        }
    }

    private sealed interface Etiqueta permits EtAcceso, EtVehiculo, EtPie {}
    private record EtAcceso(int segundos) implements Etiqueta {}
    private record EtVehiculo(int patron, int posViaje, int posSubida, int paradaSubida) implements Etiqueta {}
    private record EtPie(int desde, int segundos) implements Etiqueta {}

    private final HorarioDia h;
    private final Ajustes aj;

    public Raptor(HorarioDia horario, Ajustes ajustes) {
        this.h = horario;
        this.aj = ajustes != null ? ajustes : Ajustes.NINGUNO;
    }

    /**
     * @param acceso   parada → segundos andando desde el origen
     * @param egreso   parada → segundos andando hasta el destino
     * @param salida   hora de salida (segundos del día de servicio)
     * @param maxVehiculos  número máximo de trenes/buses (transbordos + 1)
     * @return la mejor opción para cada número de vehículos que mejora a las anteriores
     */
    public List<Resultado> buscar(Map<Integer, Integer> acceso, Map<Integer, Integer> egreso,
                                  int salida, int maxVehiculos) {
        int n = h.red.numParadas;
        int rondas = Math.max(1, maxVehiculos);
        int[][] llegada = new int[rondas + 1][n];
        Etiqueta[][] etiqueta = new Etiqueta[rondas + 1][n];
        int[] mejor = new int[n];
        Arrays.fill(mejor, INF);
        for (int[] fila : llegada) Arrays.fill(fila, INF);

        BitSet marcadas = new BitSet(n);
        for (var e : acceso.entrySet()) {
            int s = e.getKey();
            if (!aj.paradaPermitida(s)) continue;
            int t = salida + e.getValue();
            if (t < llegada[0][s]) {
                llegada[0][s] = t;
                mejor[s] = t;
                etiqueta[0][s] = new EtAcceso(e.getValue());
                marcadas.set(s);
            }
        }

        int mejorDestino = INF;
        List<Resultado> resultados = new ArrayList<>();

        for (int k = 1; k <= rondas && !marcadas.isEmpty(); k++) {
            System.arraycopy(llegada[k - 1], 0, llegada[k], 0, n);

            // 1. Patrones que pasan por las paradas mejoradas en la ronda anterior
            Map<Integer, Integer> cola = new HashMap<>();
            for (int s = marcadas.nextSetBit(0); s >= 0; s = marcadas.nextSetBit(s + 1)) {
                int[] pats = h.paradaPatrones[s];
                int[] pos = h.paradaPosEnPatron[s];
                for (int i = 0; i < pats.length; i++) cola.merge(pats[i], pos[i], Math::min);
            }
            BitSet mejoradas = new BitSet(n);

            // 2. Recorrer cada patrón subiendo al primer viaje que se pueda coger
            for (var e : cola.entrySet()) {
                int p = e.getKey();
                int linea = h.patronLinea[p];
                if (aj.lineaBloqueada(linea)) continue;
                int[] paradas = h.patronParadas[p];
                int np = paradas.length;
                int penal = aj.penalizacionLinea(linea);
                int viajeK = -1, posSubida = -1, paradaSubida = -1;

                for (int i = e.getValue(); i < np; i++) {
                    int s = paradas[i];
                    if (viajeK >= 0 && aj.paradaPermitida(s)) {
                        int t = llegadaViaje(p, viajeK, i) + penal;
                        if (t < mejor[s] && t < mejorDestino) {
                            llegada[k][s] = t;
                            mejor[s] = t;
                            etiqueta[k][s] = new EtVehiculo(p, viajeK, posSubida, paradaSubida);
                            mejoradas.set(s);
                        }
                    }
                    int previa = llegada[k - 1][s];
                    if (previa < INF && i < np - 1 && aj.paradaPermitida(s)
                            && (viajeK < 0 || previa <= salidaViaje(p, viajeK, i))) {
                        int otro = primerViaje(p, i, previa);
                        if (otro >= 0 && (viajeK < 0 || salidaViaje(p, otro, i) < salidaViaje(p, viajeK, i))) {
                            viajeK = otro;
                            posSubida = i;
                            paradaSubida = s;
                        }
                    }
                }
            }

            // 3. Transbordos andando desde las paradas a las que se ha llegado en vehículo
            BitSet siguientes = (BitSet) mejoradas.clone();
            for (int s = mejoradas.nextSetBit(0); s >= 0; s = mejoradas.nextSetBit(s + 1)) {
                int[] dest = h.red.transbordoDestino[s];
                int[] seg = h.red.transbordoSegundos[s];
                for (int j = 0; j < dest.length; j++) {
                    int d = dest[j];
                    int t = llegada[k][s] + seg[j];
                    if (t < mejor[d] && t < mejorDestino && aj.paradaPermitida(d)) {
                        llegada[k][d] = t;
                        mejor[d] = t;
                        etiqueta[k][d] = new EtPie(s, seg[j]);
                        siguientes.set(d);
                    }
                }
            }
            marcadas = siguientes;

            // 4. ¿Mejora esta ronda la llegada al destino?
            int mejorEsta = INF, paradaFinal = -1;
            for (var e : egreso.entrySet()) {
                int s = e.getKey();
                if (llegada[k][s] >= INF || etiqueta[k][s] == null) continue;
                int t = llegada[k][s] + e.getValue();
                if (t < mejorEsta) {
                    mejorEsta = t;
                    paradaFinal = s;
                }
            }
            if (paradaFinal >= 0 && mejorEsta < mejorDestino) {
                mejorDestino = mejorEsta;
                List<Tramo> tramos = reconstruir(llegada, etiqueta, k, paradaFinal);
                tramos.add(new Egreso(paradaFinal, egreso.get(paradaFinal)));
                resultados.add(new Resultado(mejorEsta, contarVehiculos(tramos), tramos));
            }
        }
        return resultados;
    }

    private List<Tramo> reconstruir(int[][] llegada, Etiqueta[][] etiqueta, int ronda, int parada) {
        LinkedList<Tramo> tramos = new LinkedList<>();
        int k = ronda, s = parada;
        while (true) {
            while (k > 0 && etiqueta[k][s] == null) k--;
            Etiqueta et = etiqueta[k][s];
            if (et == null) throw new IllegalStateException("Etiqueta perdida en la parada " + s);
            switch (et) {
                case EtAcceso a -> {
                    tramos.addFirst(new Acceso(s, a.segundos()));
                    return new ArrayList<>(tramos);
                }
                case EtPie pie -> {
                    tramos.addFirst(new APie(pie.desde(), s, llegada[k][pie.desde()], pie.segundos()));
                    s = pie.desde();
                }
                case EtVehiculo v -> {
                    int[] paradas = h.patronParadas[v.patron()];
                    int posBajada = -1;
                    for (int i = v.posSubida() + 1; i < paradas.length; i++) {
                        if (paradas[i] == s) {
                            posBajada = i;
                            break;
                        }
                    }
                    tramos.addFirst(new EnVehiculo(v.patron(), v.posViaje(),
                            h.patronViajes[v.patron()][v.posViaje()], v.posSubida(), posBajada,
                            salidaViaje(v.patron(), v.posViaje(), v.posSubida()),
                            llegadaViaje(v.patron(), v.posViaje(), posBajada)));
                    s = v.paradaSubida();
                    k--;
                }
            }
        }
    }

    private static int contarVehiculos(List<Tramo> tramos) {
        int c = 0;
        for (Tramo t : tramos) if (t instanceof EnVehiculo) c++;
        return c;
    }

    /** Primer viaje (posición en el patrón) que sale de la posición i a partir de {@code desde}. */
    private int primerViaje(int p, int i, int desde) {
        int[] viajes = h.patronViajes[p];
        int np = h.patronParadas[p].length;
        int[] sal = h.patronSalida[p];
        int lo = 0, hi = viajes.length;
        int objetivo = desde - VENTANA_RETRASO_SEG;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (sal[mid * np + i] < objetivo) lo = mid + 1; else hi = mid;
        }
        int mejorPos = -1, mejorSalida = INF;
        for (int k = lo; k < viajes.length; k++) {
            int programada = sal[k * np + i];
            if (programada - VENTANA_RETRASO_SEG > mejorSalida) break;
            if (aj.cancelado(viajes[k])) continue;
            int real = programada + aj.retraso(viajes[k], i);
            if (real >= desde && real < mejorSalida) {
                mejorSalida = real;
                mejorPos = k;
            }
        }
        return mejorPos;
    }

    int salidaViaje(int p, int posViaje, int i) {
        int np = h.patronParadas[p].length;
        return h.patronSalida[p][posViaje * np + i] + aj.retraso(h.patronViajes[p][posViaje], i);
    }

    int llegadaViaje(int p, int posViaje, int i) {
        int np = h.patronParadas[p].length;
        return h.patronLlegada[p][posViaje * np + i] + aj.retraso(h.patronViajes[p][posViaje], i);
    }
}
