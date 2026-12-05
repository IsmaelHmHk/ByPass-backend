package com.bypass.backend.avisos;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ActividadChatTest {

    @Test
    void pocosViajerosNoGeneranAviso() {
        assertNull(ActividadChat.evaluar(2, 6, List.of("tren parado", "sigue parado"), 15, 3));
    }

    @Test
    void detectaTrenParadoAunqueHayaTildesYMayusculas() {
        var r = ActividadChat.evaluar(3, 4, List.of("Estamos DETENIDOS en Atocha",
                "el tren no se mueve", "avería en Sol", "alguien sabe algo?"), 15, 3);
        assertEquals(ActividadChat.Tema.PARADO, r.tema());
        assertEquals(AvisosService.Gravedad.AVISO, r.gravedad());
        assertTrue(r.descripcion().startsWith("Posible tren parado"));
        assertTrue(r.descripcion().contains("3 viajeros"));
    }

    @Test
    void muchosViajerosConRetrasosSubeARetrasos() {
        var r = ActividadChat.evaluar(5, 5, List.of("llevo 20 min esperando", "va con retraso",
                "llega tarde otra vez", "no viene", "fatal"), 15, 3);
        assertEquals(ActividadChat.Tema.RETRASO, r.tema());
        assertEquals(AvisosService.Gravedad.RETRASOS, r.gravedad());
    }

    @Test
    void aglomeracionNuncaPasaDeAviso() {
        var r = ActividadChat.evaluar(8, 8, List.of("va petado", "lleno hasta arriba", "no cabe ni un alfiler",
                "a tope", "mucha gente", "petadísimo", "lleno", "imposible subir"), 15, 3);
        assertEquals(ActividadChat.Tema.AGLOMERACION, r.tema());
        assertEquals(AvisosService.Gravedad.AVISO, r.gravedad());
    }

    @Test
    void sinTemaClaroEsPosibleIncidencia() {
        var r = ActividadChat.evaluar(3, 3, List.of("hola", "qué pasa", "alguien sabe algo"), 15, 3);
        assertEquals(ActividadChat.Tema.OTRO, r.tema());
        assertTrue(r.descripcion().startsWith("Posible incidencia"));
    }
}
