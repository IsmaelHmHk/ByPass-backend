package com.bypass.backend.avisos;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Convierte la actividad del chat de una línea en un aviso automático: si varios viajeros
 * distintos escriben en pocos minutos, algo pasa. Por las palabras que usan se intenta
 * adivinar qué (tren parado, retrasos, aglomeración...). Nunca es un aviso grave: como mucho
 * "retrasos", porque nadie lo ha confirmado.
 */
public final class ActividadChat {

    private ActividadChat() {}

    public enum Tema {
        PARADO("Posible tren parado o avería",
                "parad", "deten", "no se mueve", "no avanza", "averia", "averiad", "atascad", "encerrad",
                "evacu", "bloquead", "sin servicio", "no pasa", "no hay trenes", "cortad", "corte"),
        RETRASO("Posibles retrasos",
                "retras", "tarde", "llevo", "esperando", "esperar", "no llega", "no viene", "lento",
                "minutos", "frecuencia"),
        AGLOMERACION("Posible aglomeración",
                "lleno", "llenisimo", "petad", "a tope", "no cabe", "gente", "masific", "aglomera"),
        OTRO("Posible incidencia");

        final String titulo;
        final List<String> palabras;

        Tema(String titulo, String... palabras) {
            this.titulo = titulo;
            this.palabras = List.of(palabras);
        }
    }

    public record Resultado(Tema tema, AvisosService.Gravedad gravedad, String descripcion) {}

    private static final Pattern TILDES = Pattern.compile("\\p{M}");

    /**
     * @param usuarios   viajeros distintos que han escrito en la ventana
     * @param mensajes   número de mensajes
     * @param textos     los mensajes
     * @param minutos    tamaño de la ventana
     * @param minimo     viajeros distintos necesarios para avisar
     * @return null si no hay actividad suficiente
     */
    public static Resultado evaluar(int usuarios, int mensajes, List<String> textos, int minutos, int minimo) {
        if (usuarios < minimo) return null;
        Map<Tema, Integer> votos = new EnumMap<>(Tema.class);
        for (String t : textos) {
            String n = normalizar(t);
            // Cada mensaje vota a un solo tema, el más concreto
            for (Tema tema : Tema.values()) {
                if (tema.palabras.stream().anyMatch(n::contains)) {
                    votos.merge(tema, 1, Integer::sum);
                    break;
                }
            }
        }
        Tema tema = votos.entrySet().stream()
                .filter(e -> e.getValue() * 3 >= textos.size()) // al menos un tercio de los mensajes
                .max(Map.Entry.<Tema, Integer>comparingByValue()
                        .thenComparing(e -> -e.getKey().ordinal()))
                .map(Map.Entry::getKey)
                .orElse(Tema.OTRO);
        AvisosService.Gravedad gravedad = usuarios >= minimo + 2 && (tema == Tema.PARADO || tema == Tema.RETRASO)
                ? AvisosService.Gravedad.RETRASOS
                : AvisosService.Gravedad.AVISO;
        String descripcion = tema.titulo + ": " + usuarios + " viajeros lo están comentando en el chat de la línea"
                + " (" + mensajes + " mensajes en " + minutos + " min). Sin confirmar.";
        return new Resultado(tema, gravedad, descripcion);
    }

    static String normalizar(String s) {
        if (s == null) return "";
        return TILDES.matcher(Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)).replaceAll("");
    }
}
