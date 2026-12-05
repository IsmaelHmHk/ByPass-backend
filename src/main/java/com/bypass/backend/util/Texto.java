package com.bypass.backend.util;

import java.text.Normalizer;
import java.util.regex.Pattern;

public final class Texto {

    private static final Pattern DIACRITICOS = Pattern.compile("\\p{M}+");
    private static final Pattern NO_ALFANUM = Pattern.compile("[^a-z0-9 ]+");
    private static final Pattern ESPACIOS = Pattern.compile("\\s+");
    /** Palabras que no ayudan a reconocer un sitio ("Madrid - Sol (Cercanías)" ≈ "SOL"). */
    private static final Pattern RUIDO = Pattern.compile(
            "\\b(madrid|cercanias|estacion|intercambiador|metro|apeadero|clara campoamor)\\b");

    private Texto() {}

    /** Minúsculas, sin tildes, sin signos y con un solo espacio entre palabras. */
    public static String normalizar(String s) {
        if (s == null) return "";
        String t = Normalizer.normalize(s, Normalizer.Form.NFD);
        t = DIACRITICOS.matcher(t).replaceAll("").toLowerCase();
        t = NO_ALFANUM.matcher(t).replaceAll(" ");
        return ESPACIOS.matcher(t).replaceAll(" ").trim();
    }

    /** Nombre base para decidir si dos paradas son "el mismo sitio". */
    public static String nombreBase(String s) {
        String t = normalizar(s);
        t = t.replaceAll("\\([^)]*\\)", " ");
        t = RUIDO.matcher(t).replaceAll(" ");
        return ESPACIOS.matcher(t).replaceAll(" ").trim();
    }

    /** "SOL" → "Sol", "PUERTA DEL SUR" → "Puerta del Sur"; respeta nombres ya en mixto. */
    public static String bonito(String s) {
        if (s == null || s.isBlank()) return s;
        String limpio = ESPACIOS.matcher(s).replaceAll(" ").trim();
        if (!limpio.equals(limpio.toUpperCase())) return limpio;
        StringBuilder sb = new StringBuilder();
        for (String w : limpio.toLowerCase().split(" ")) {
            if (!sb.isEmpty()) sb.append(' ');
            if (w.matches("(de|del|la|las|los|el|y|a)") ) {
                sb.append(w);
            } else if (!w.isEmpty()) {
                sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
            }
        }
        if (!sb.isEmpty()) sb.setCharAt(0, Character.toUpperCase(sb.charAt(0)));
        return sb.toString();
    }

    /** Distancia en metros entre dos coordenadas (fórmula del haversine). */
    public static double distanciaMetros(double lat1, double lon1, double lat2, double lon2) {
        final double r = 6_371_000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return r * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }
}
