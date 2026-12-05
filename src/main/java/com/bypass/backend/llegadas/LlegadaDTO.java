package com.bypass.backend.llegadas;

/**
 * Una salida de una parada.
 *
 * @param minutos         minutos que faltan (con el retraso ya aplicado)
 * @param hora            hora estimada de salida (HH:mm)
 * @param horaProgramada  hora del horario oficial (HH:mm)
 * @param fuente          TIEMPO_REAL, PROGRAMADO o FRECUENCIA
 * @param estado          EN_HORA, RETRASADO o SUPRIMIDO
 * @param cadaMin         solo si fuente = FRECUENCIA: cada cuántos minutos pasa
 * @param estadoLinea     NORMAL, AVISO, RETRASOS o GRAVE según los avisos activos de la línea
 */
public record LlegadaDTO(
        String idParada,
        String parada,
        String idLinea,
        String linea,
        String color,
        String colorTexto,
        String modo,
        String operador,
        String destino,
        int minutos,
        String hora,
        String horaProgramada,
        int retrasoMin,
        String fuente,
        String estado,
        Integer cadaMin,
        String estadoLinea,
        String idViaje
) {}
