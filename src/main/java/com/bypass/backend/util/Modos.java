package com.bypass.backend.util;

/** Modos de transporte normalizados que usa toda la API. */
public final class Modos {

    public static final String CERCANIAS = "CERCANIAS";
    public static final String METRO = "METRO";
    public static final String METRO_LIGERO = "METRO_LIGERO";
    public static final String BUS_EMT = "BUS_EMT";
    public static final String BUS_INTERURBANO = "BUS_INTERURBANO";
    public static final String BUS_URBANO = "BUS_URBANO";
    public static final String OTRO = "OTRO";

    private Modos() {}

    /**
     * Deduce el modo a partir del operador con el que se importó el GTFS y, si no
     * basta, del route_type estándar de GTFS.
     */
    public static String desdeOperador(String operador, Integer routeType) {
        if (operador != null) {
            String op = operador.toUpperCase();
            if (op.contains("RENFE") || op.contains("CERCANIAS")) return CERCANIAS;
            if (op.contains("LIGERO")) return METRO_LIGERO;
            if (op.contains("METRO")) return METRO;
            if (op.contains("EMT")) return BUS_EMT;
            if (op.contains("INTERURBANO")) return BUS_INTERURBANO;
            if (op.contains("URBANO")) return BUS_URBANO;
        }
        if (routeType == null) return OTRO;
        return switch (routeType) {
            case 0, 900 -> METRO_LIGERO;
            case 1, 400, 401 -> METRO;
            case 2, 100, 109 -> CERCANIAS;
            case 3, 700, 702, 704 -> BUS_URBANO;
            default -> OTRO;
        };
    }

    public static boolean esBus(String modo) {
        return modo != null && modo.startsWith("BUS");
    }
}
