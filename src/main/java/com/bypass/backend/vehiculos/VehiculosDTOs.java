package com.bypass.backend.vehiculos;

import java.util.List;

/** Respuesta de GET /api/v1/vehiculos. */
public final class VehiculosDTOs {

    private VehiculosDTOs() {}

    /** Horas en segundos Unix, ya con el retraso aplicado. */
    public record ParadaDTO(String nombre, double lat, double lon, long llegada, long salida) {}

    /**
     * @param fuente   TIEMPO_REAL, PROGRAMADO o FRECUENCIA (posición estimada con el intervalo de paso)
     * @param paradas  la última parada por la que ha pasado y las siguientes (para moverlo sin preguntar cada segundo)
     * @param trazos   trazado entre cada par de paradas consecutivas, puntos [lon, lat]
     */
    public record VehiculoDTO(String id, String idLinea, String linea, String color, String colorTexto,
                              String modo, String destino, String fuente, int retrasoSeg,
                              List<ParadaDTO> paradas, List<List<double[]>> trazos) {}

    public record VehiculosDTO(long ahora, int total, List<VehiculoDTO> vehiculos) {}
}
