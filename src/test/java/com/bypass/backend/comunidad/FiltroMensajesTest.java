package com.bypass.backend.comunidad;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class FiltroMensajesTest {

    @Test
    void mensajeNormalPasaLimpio() {
        var r = FiltroMensajes.revisar("  En la L5   hay retrasos​ en Callao  ");
        assertTrue(r.valido());
        assertEquals("En la L5 hay retrasos en Callao", r.texto());
    }

    @Test
    void rechazaEnlacesYTelefonos() {
        assertFalse(FiltroMensajes.revisar("mirad esto https://spam.example").valido());
        assertFalse(FiltroMensajes.revisar("entrad en www.algo.es").valido());
        assertFalse(FiltroMensajes.revisar("compro abono, llamad al 612 345 678").valido());
        assertFalse(FiltroMensajes.revisar("ganamos.com tiene ofertas").valido());
    }

    @Test
    void noConfundeNumerosDeLineaNiHorasConTelefonos() {
        assertTrue(FiltroMensajes.revisar("La 79 lleva 20 min sin pasar, son las 08:15").valido());
        assertTrue(FiltroMensajes.revisar("Tren 1025D parado en Atocha").valido());
    }

    @Test
    void longitudYRuido() {
        assertFalse(FiltroMensajes.revisar("ok").valido());
        assertFalse(FiltroMensajes.revisar("retraso ".repeat(40)).valido());
        assertEquals("nooo", FiltroMensajes.revisar("noooooooooooooo").texto());
    }

    @Test
    void gritosSePasanAMinusculas() {
        assertEquals("No pasa ningun tren por sol desde hace rato",
                FiltroMensajes.revisar("NO PASA NINGUN TREN POR SOL DESDE HACE RATO").texto());
        assertEquals("C4 parada en Atocha", FiltroMensajes.revisar("C4 parada en Atocha").texto());
    }

    @Test
    void nivelDelAutor() {
        assertEquals("OFICIAL", ChatLineaService.nivel("sistema_gtfsrt@bypass.local", "VIAJERO", BigDecimal.ONE));
        assertEquals("MODERADOR", ChatLineaService.nivel("a@b.c", "ADMIN", BigDecimal.ONE));
        assertEquals("MUY_FIABLE", ChatLineaService.nivel("a@b.c", "VIAJERO", new BigDecimal("4.00")));
        assertEquals("FIABLE", ChatLineaService.nivel("a@b.c", "VIAJERO", new BigDecimal("2.50")));
        assertEquals("VIAJERO", ChatLineaService.nivel("a@b.c", "VIAJERO", new BigDecimal("1.00")));
    }
}
