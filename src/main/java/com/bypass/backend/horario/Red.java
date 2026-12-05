package com.bypass.backend.horario;

import com.bypass.backend.util.Texto;

import java.util.*;

/**
 * Foto en memoria de la red: paradas, líneas y transbordos a pie.
 * Todo se indexa con enteros para que el planificador y el panel de llegadas sean rápidos.
 * Es inmutable: cuando se importa un GTFS se construye una nueva.
 */
public final class Red {

    // ---- Paradas ----
    public final int numParadas;
    public final String[] paradaId;
    public final String[] paradaNombre;
    /** Nombre en minúsculas y sin tildes, para el buscador. */
    public final String[] paradaNombreNorm;
    public final String[] paradaCodigo;
    public final String[] paradaModo;
    public final String[] paradaOperador;
    public final String[] paradaGrupo;
    public final boolean[] paradaPmr;
    public final double[] lat;
    public final double[] lon;
    private final Map<String, Integer> indiceParada;
    private final Map<String, int[]> miembrosGrupo;

    // ---- Líneas ----
    public final String[] lineaId;
    public final LineaInfo[] linea;
    private final Map<String, Integer> indiceLinea;

    // ---- Transbordos a pie (por parada de origen) ----
    public final int[][] transbordoDestino;
    public final int[][] transbordoSegundos;

    // ---- Rejilla espacial para buscar paradas cercanas ----
    private static final double CELDA_GRADOS = 0.005; // ~ 450 m en latitud
    private final Map<Long, int[]> rejilla;

    public record LineaInfo(String id, String codigo, String nombre, String operador, String modo,
                            String color, String colorTexto) {}

    public record ParadaInput(String id, String nombre, String codigo, String modo, String operador,
                              String grupo, boolean pmr, double lat, double lon) {}

    public record EnlaceInput(String origen, String destino, int segundos) {}

    public Red(List<ParadaInput> paradas, List<LineaInfo> lineas, List<EnlaceInput> enlaces,
               double radioTransbordoM, double velocidadPie, double factorRodeo) {
        numParadas = paradas.size();
        paradaId = new String[numParadas];
        paradaNombre = new String[numParadas];
        paradaNombreNorm = new String[numParadas];
        paradaCodigo = new String[numParadas];
        paradaModo = new String[numParadas];
        paradaOperador = new String[numParadas];
        paradaGrupo = new String[numParadas];
        paradaPmr = new boolean[numParadas];
        lat = new double[numParadas];
        lon = new double[numParadas];
        indiceParada = new HashMap<>(numParadas * 2);
        Map<String, List<Integer>> grupos = new HashMap<>();
        Map<Long, List<Integer>> celdas = new HashMap<>();

        for (int i = 0; i < numParadas; i++) {
            ParadaInput p = paradas.get(i);
            paradaId[i] = p.id();
            paradaNombre[i] = Texto.bonito(p.nombre());
            paradaNombreNorm[i] = Texto.normalizar(p.nombre());
            paradaCodigo[i] = p.codigo();
            paradaModo[i] = p.modo();
            paradaOperador[i] = p.operador();
            paradaGrupo[i] = p.grupo() != null ? p.grupo() : p.id();
            paradaPmr[i] = p.pmr();
            lat[i] = p.lat();
            lon[i] = p.lon();
            indiceParada.put(p.id(), i);
            grupos.computeIfAbsent(paradaGrupo[i], k -> new ArrayList<>()).add(i);
            celdas.computeIfAbsent(celda(p.lat(), p.lon()), k -> new ArrayList<>()).add(i);
        }
        miembrosGrupo = new HashMap<>();
        grupos.forEach((k, v) -> miembrosGrupo.put(k, v.stream().mapToInt(Integer::intValue).toArray()));
        rejilla = new HashMap<>();
        celdas.forEach((k, v) -> rejilla.put(k, v.stream().mapToInt(Integer::intValue).toArray()));

        lineaId = new String[lineas.size()];
        linea = new LineaInfo[lineas.size()];
        indiceLinea = new HashMap<>();
        for (int i = 0; i < lineas.size(); i++) {
            linea[i] = lineas.get(i);
            lineaId[i] = lineas.get(i).id();
            indiceLinea.put(lineaId[i], i);
        }

        // Transbordos: paradas a menos de radioTransbordoM (tiempo estimado andando)
        // y enlaces de intercambiador, que mandan sobre la estimación.
        List<Map<Integer, Integer>> trans = new ArrayList<>(numParadas);
        for (int i = 0; i < numParadas; i++) trans.add(new HashMap<>());
        for (int i = 0; i < numParadas; i++) {
            for (int j : cercanas(lat[i], lon[i], radioTransbordoM)) {
                if (j == i) continue;
                double d = Texto.distanciaMetros(lat[i], lon[i], lat[j], lon[j]);
                int seg = (int) Math.ceil(d * factorRodeo / velocidadPie);
                // Cambiar de andén dentro de la misma estación nunca es instantáneo
                if (paradaGrupo[i].equals(paradaGrupo[j])) seg = Math.max(seg, 120);
                else seg = Math.max(seg, 60);
                trans.get(i).merge(j, seg, Math::min);
            }
        }
        for (EnlaceInput e : enlaces) {
            Integer a = indiceParada.get(e.origen());
            Integer b = indiceParada.get(e.destino());
            if (a != null && b != null && !a.equals(b)) trans.get(a).put(b, e.segundos());
        }
        transbordoDestino = new int[numParadas][];
        transbordoSegundos = new int[numParadas][];
        for (int i = 0; i < numParadas; i++) {
            Map<Integer, Integer> m = trans.get(i);
            transbordoDestino[i] = new int[m.size()];
            transbordoSegundos[i] = new int[m.size()];
            int k = 0;
            for (var en : m.entrySet()) {
                transbordoDestino[i][k] = en.getKey();
                transbordoSegundos[i][k] = en.getValue();
                k++;
            }
        }
    }

    public Integer parada(String id) {
        return indiceParada.get(id);
    }

    public Integer linea(String id) {
        return indiceLinea.get(id);
    }

    /** Todas las paradas del mismo sitio (incluida la propia). */
    public int[] grupoDe(int parada) {
        int[] m = miembrosGrupo.get(paradaGrupo[parada]);
        return m != null ? m : new int[]{parada};
    }

    /** Paradas a menos de {@code radioM} metros, sin ordenar. */
    public List<Integer> cercanas(double la, double lo, double radioM) {
        int alcance = (int) Math.ceil(radioM / 400.0) + 1;
        long cLat = (long) Math.floor(la / CELDA_GRADOS);
        long cLon = (long) Math.floor(lo / CELDA_GRADOS);
        List<Integer> res = new ArrayList<>();
        for (long a = cLat - alcance; a <= cLat + alcance; a++) {
            for (long b = cLon - alcance; b <= cLon + alcance; b++) {
                int[] en = rejilla.get(clave(a, b));
                if (en == null) continue;
                for (int i : en) {
                    if (Texto.distanciaMetros(la, lo, lat[i], lon[i]) <= radioM) res.add(i);
                }
            }
        }
        return res;
    }

    /** Paradas dentro de un recuadro del mapa (como mucho {@code limite}). */
    public List<Integer> enRecuadro(double minLat, double minLon, double maxLat, double maxLon, int limite) {
        List<Integer> res = new ArrayList<>();
        long a0 = (long) Math.floor(minLat / CELDA_GRADOS), a1 = (long) Math.floor(maxLat / CELDA_GRADOS);
        long b0 = (long) Math.floor(minLon / CELDA_GRADOS), b1 = (long) Math.floor(maxLon / CELDA_GRADOS);
        for (long a = a0; a <= a1; a++) {
            for (long b = b0; b <= b1; b++) {
                int[] en = rejilla.get(clave(a, b));
                if (en == null) continue;
                for (int i : en) {
                    if (lat[i] >= minLat && lat[i] <= maxLat && lon[i] >= minLon && lon[i] <= maxLon) {
                        res.add(i);
                        if (res.size() >= limite) return res;
                    }
                }
            }
        }
        return res;
    }

    private static long celda(double la, double lo) {
        return clave((long) Math.floor(la / CELDA_GRADOS), (long) Math.floor(lo / CELDA_GRADOS));
    }

    private static long clave(long a, long b) {
        return (a << 32) ^ (b & 0xffffffffL);
    }
}
