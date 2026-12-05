package com.bypass.backend.llegadas;

import java.time.ZonedDateTime;
import java.util.List;

/**
 * Punto de enganche para conectores de tiempo real que no son GTFS-RT, como la API de
 * llegadas de la EMT (MobilityLabs, ver {@code EmtLlegadas}) o la del Consorcio: basta con
 * crear un {@code @Component} que implemente esta interfaz.
 */
public interface FuenteLlegadas {

    /** ¿Sabe esta fuente dar datos en vivo para esta parada? */
    boolean soporta(String idParada, String operador);

    /**
     * Recibe las salidas calculadas con el horario y devuelve la lista combinada:
     * normalmente sustituye las programadas de esa parada por las que da la API en vivo.
     */
    List<LlegadaDTO> combinar(String idParada, List<LlegadaDTO> calculadas, ZonedDateTime ahora);

    /**
     * Paradas que no están en el horario pero de las que esta fuente sí sabe dar llegadas en
     * vivo (p. ej. las de EMT descargadas de su API). {@code null} si no es de esta fuente.
     */
    default PanelLlegadasDTO.ParadaRef paradaSinHorario(String idParada) {
        return null;
    }
}
