package com.bypass.backend.comunidad;

import java.util.regex.Pattern;

/**
 * Limpieza y reglas básicas de los mensajes del chat. La moderación de verdad la hacen las
 * denuncias de los usuarios; esto solo quita lo más evidente (enlaces, teléfonos, ruido).
 */
public final class FiltroMensajes {

    public static final int MIN = 3;
    public static final int MAX = 280;

    private static final Pattern CONTROL = Pattern.compile("[\\p{Cntrl}&&[^\\n]]|[\\u200B-\\u200F\\u2028-\\u202E\\u2066-\\u2069\\uFEFF]");
    private static final Pattern ESPACIOS = Pattern.compile("[ \\t]+");
    private static final Pattern SALTOS = Pattern.compile("\\n{3,}");
    private static final Pattern ENLACE = Pattern.compile(
            "(?i)(https?://|www\\.|\\b[a-z0-9-]{2,}\\.(com|es|net|org|io|ly|me|info|xyz|link|app|gg|co)\\b)");
    /** Teléfonos españoles (9 cifras, con o sin espacios o prefijo). */
    private static final Pattern TELEFONO = Pattern.compile("(\\+?34[ .-]?)?\\b[6789](?:[ .-]?\\d){8}\\b");
    private static final Pattern REPETIDO = Pattern.compile("(.)\\1{7,}");

    private FiltroMensajes() {}

    /** Resultado: el texto limpio o el motivo por el que se rechaza. */
    public record Resultado(String texto, String error) {
        public boolean valido() { return error == null; }
    }

    public static Resultado revisar(String entrada) {
        if (entrada == null) return new Resultado(null, "El mensaje está vacío.");
        String t = CONTROL.matcher(entrada).replaceAll("");
        t = t.replace("\r", "");
        t = ESPACIOS.matcher(t).replaceAll(" ");
        t = SALTOS.matcher(t).replaceAll("\n\n");
        t = REPETIDO.matcher(t).replaceAll("$1$1$1");
        t = t.strip();
        if (t.length() < MIN) return new Resultado(null, "El mensaje es demasiado corto.");
        if (t.length() > MAX) return new Resultado(null, "El mensaje no puede pasar de " + MAX + " caracteres.");
        if (ENLACE.matcher(t).find()) return new Resultado(null, "No se permiten enlaces en el chat.");
        if (TELEFONO.matcher(t).find()) return new Resultado(null, "No se permiten números de teléfono en el chat.");
        if (gritando(t)) t = t.charAt(0) + t.substring(1).toLowerCase();
        return new Resultado(t, null);
    }

    /** Más del 80 % de las letras en mayúscula y al menos 15 letras: se pasa a minúsculas. */
    static boolean gritando(String t) {
        int letras = 0, mayus = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (Character.isLetter(c)) {
                letras++;
                if (Character.isUpperCase(c)) mayus++;
            }
        }
        return letras >= 15 && mayus * 10 > letras * 8;
    }
}
