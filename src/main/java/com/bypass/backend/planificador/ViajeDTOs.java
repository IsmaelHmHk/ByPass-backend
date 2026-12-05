package com.bypass.backend.planificador;

import java.util.List;

/** Respuesta de /api/v1/viajes. */
public final class ViajeDTOs {

    private ViajeDTOs() {}

    public record PuntoDTO(String idParada, String nombre, double latitud, double longitud) {}

    /**
     * @param tipo         A_PIE o TRANSPORTE
     * @param fuente       TIEMPO_REAL, PROGRAMADO o FRECUENCIA (solo TRANSPORTE)
     * @param estadoLinea  NORMAL, AVISO, RETRASOS o GRAVE
     */
    public record TramoDTO(
            String tipo,
            String modo,
            String operador,
            String idLinea,
            String linea,
            String color,
            String colorTexto,
            String direccion,
            PuntoDTO desde,
            PuntoDTO hasta,
            String salida,
            String llegada,
            int duracionMin,
            int esperaMin,
            int numParadas,
            List<String> paradasIntermedias,
            String fuente,
            int retrasoMin,
            String estadoLinea,
            String idViaje,
            Integer metros,
            /** Trazado para el mapa: puntos [lon, lat] */
            List<double[]> geometria
    ) {}

    /**
     * @param etiquetas  RECOMENDADA, BYPASS, MAS_RAPIDA, MENOS_TRANSBORDOS, MENOS_ANDAR, AFECTADA_INCIDENCIA
     * @param fiabilidad ALTA (horario o tiempo real), MEDIA (frecuencias o retrasos reportados), BAJA (incidencia grave)
     */
    public record ItinerarioDTO(
            String id,
            List<String> etiquetas,
            String salida,
            String llegada,
            int duracionMin,
            int transbordos,
            int minutosAndando,
            boolean accesiblePmr,
            String fiabilidad,
            String resumen,
            List<TramoDTO> tramos
    ) {}

    public record ViajesRespuestaDTO(
            PuntoDTO origen,
            PuntoDTO destino,
            String fecha,
            String horaConsulta,
            boolean hayBypass,
            String mensajeBypass,
            List<ItinerarioDTO> itinerarios
    ) {}
}
