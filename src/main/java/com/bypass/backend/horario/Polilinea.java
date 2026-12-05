package com.bypass.backend.horario;

import java.util.ArrayList;
import java.util.List;

/**
 * Polilíneas codificadas (algoritmo de Google, precisión 1e-5) y recorte de un trazado
 * entre dos paradas. Los puntos van como {@code [lon, lat]}, el orden de GeoJSON y de los mapas.
 */
public final class Polilinea {

    private Polilinea() {}

    public static String codificar(List<double[]> puntos) {
        StringBuilder sb = new StringBuilder();
        long pLat = 0, pLon = 0;
        for (double[] p : puntos) {
            long lat = Math.round(p[1] * 1e5);
            long lon = Math.round(p[0] * 1e5);
            escribir(sb, lat - pLat);
            escribir(sb, lon - pLon);
            pLat = lat;
            pLon = lon;
        }
        return sb.toString();
    }

    public static List<double[]> decodificar(String s) {
        List<double[]> res = new ArrayList<>();
        int i = 0;
        long lat = 0, lon = 0;
        while (i < s.length()) {
            long[] r = leer(s, i);
            lat += r[0];
            r = leer(s, (int) r[1]);
            lon += r[0];
            i = (int) r[1];
            res.add(new double[]{lon / 1e5, lat / 1e5});
        }
        return res;
    }

    /**
     * Trozo del trazado entre dos paradas. Busca el punto más cercano a la parada de subida y,
     * a partir de él, el más cercano a la de bajada (así funciona aunque la línea pase dos veces
     * cerca del mismo sitio). Devuelve null si el trazado no pasa cerca de las paradas.
     */
    public static List<double[]> recortar(List<double[]> trazado, double[] desde, double[] hasta) {
        if (trazado == null || trazado.size() < 2) return null;
        int i = masCercano(trazado, desde, 0);
        int j = masCercano(trazado, hasta, i);
        if (i < 0 || j < 0 || j <= i) return null;
        if (distancia2(trazado.get(i), desde) > MAX_DESVIO2 || distancia2(trazado.get(j), hasta) > MAX_DESVIO2) return null;
        List<double[]> res = new ArrayList<>(j - i + 3);
        res.add(desde);
        for (int k = i; k <= j; k++) anadirSinRepetir(res, trazado.get(k));
        anadirSinRepetir(res, hasta);
        return res;
    }

    private static void anadirSinRepetir(List<double[]> res, double[] p) {
        double[] u = res.getLast();
        if (Math.abs(u[0] - p[0]) > 1e-6 || Math.abs(u[1] - p[1]) > 1e-6) res.add(p);
    }

    /** ~300 m en grados al cuadrado (aproximación válida a la latitud de Madrid). */
    private static final double MAX_DESVIO2 = Math.pow(0.0035, 2);

    private static int masCercano(List<double[]> t, double[] p, int desde) {
        int mejor = -1;
        double d = Double.MAX_VALUE;
        for (int k = desde; k < t.size(); k++) {
            double dk = distancia2(t.get(k), p);
            if (dk < d) {
                d = dk;
                mejor = k;
            }
        }
        return mejor;
    }

    private static double distancia2(double[] a, double[] b) {
        double dx = (a[0] - b[0]) * Math.cos(Math.toRadians(40.4));
        double dy = a[1] - b[1];
        return dx * dx + dy * dy;
    }

    private static void escribir(StringBuilder sb, long v) {
        v = v < 0 ? ~(v << 1) : v << 1;
        while (v >= 0x20) {
            sb.append((char) ((0x20 | (v & 0x1f)) + 63));
            v >>= 5;
        }
        sb.append((char) (v + 63));
    }

    private static long[] leer(String s, int i) {
        long res = 0;
        int shift = 0, b;
        do {
            b = s.charAt(i++) - 63;
            res |= (long) (b & 0x1f) << shift;
            shift += 5;
        } while (b >= 0x20);
        return new long[]{(res & 1) != 0 ? ~(res >> 1) : res >> 1, i};
    }
}
