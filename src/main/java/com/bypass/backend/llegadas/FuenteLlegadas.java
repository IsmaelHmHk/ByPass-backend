package com.bypass.backend.llegadas;

import java.time.ZonedDateTime;
import java.util.List;

/**
 * Punto de enganche para conectores de tiempo real que no son GTFS-RT, como la API de
 * llegadas de la EMT (MobilityLabs) o la del Consorcio. Hoy no hay ninguno activo:
 * basta con crear un {@code @Component} que implemente esta interfaz.
 */
public interface FuenteLlegadas {

    /** ¿Sabe esta fuente dar datos en vivo para esta parada? */
    boolean soporta(String idParada, String operador);

    /**
     * Recibe las salidas calculadas con el horario y devuelve la lista combinada:
     * normalmente sustituye las programadas de esa parada por las que da la API en vivo.
     */
    List<LlegadaDTO> combinar(String idParada, List<LlegadaDTO> calculadas, ZonedDateTime ahora);
}
