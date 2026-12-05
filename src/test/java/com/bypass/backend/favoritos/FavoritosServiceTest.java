package com.bypass.backend.favoritos;

import com.bypass.backend.planificador.ViajeDTOs.*;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FavoritosServiceTest {

    private static final FavoritosService.RutaGuardadaDTO RUTA = new FavoritosService.RutaGuardadaDTO(
            1, "Casa → Trabajo", "a", "A", "b", "B", null, FavoritosService.DIAS, false);

    private static TramoDTO tren(String linea, String estadoLinea, int retraso) {
        return new TramoDTO("TRANSPORTE", "CERCANIAS", "RENFE_CERCANIAS", "id_" + linea, linea, null, null, "X",
                null, null, "08:00", "08:20", 20, 2, 5, List.of(), "PROGRAMADO", retraso, estadoLinea, "v1", null, List.of());
    }

    private static ItinerarioDTO it(List<String> etiquetas, TramoDTO... tramos) {
        return new ItinerarioDTO("i", etiquetas, "07:58", "08:25", 27, tramos.length - 1, 5, true, "ALTA", "", List.of(tramos));
    }

    private static ViajesRespuestaDTO resp(boolean bypass, ItinerarioDTO... its) {
        return new ViajesRespuestaDTO(null, null, "2026-12-05", "07:55", bypass,
                bypass ? "Incidencia grave en la línea C4." : null, List.of(its));
    }

    @Test
    void sinAvisosEsOk() {
        var e = FavoritosService.clasificar(RUTA, resp(false, it(List.of("RECOMENDADA"), tren("C4", "NORMAL", 0))), true, "07:55");
        assertEquals("OK", e.estado());
        assertTrue(e.mensaje().contains("07:58"));
    }

    @Test
    void bypassMarcaAlteradoYDevuelveLaHabitual() {
        var bypass = it(List.of("RECOMENDADA", "BYPASS"), tren("C3", "NORMAL", 0));
        var habitual = it(List.of("AFECTADA_INCIDENCIA"), tren("C4", "GRAVE", 0));
        var e = FavoritosService.clasificar(RUTA, resp(true, bypass, habitual), true, "07:55");
        assertEquals("ALTERADO", e.estado());
        assertSame(bypass, e.recomendada());
        assertSame(habitual, e.habitual());
    }

    @Test
    void incidenciaGraveSinAlternativaTambienEsAlterado() {
        var e = FavoritosService.clasificar(RUTA,
                resp(false, it(List.of("AFECTADA_INCIDENCIA"), tren("C4a", "GRAVE", 0))), true, "x");
        assertEquals("ALTERADO", e.estado());
        assertTrue(e.mensaje().contains("no hay una alternativa"));
    }

    @Test
    void retrasosPorAvisoOPorTiempoReal() {
        assertEquals("RETRASOS", FavoritosService.clasificar(RUTA,
                resp(false, it(List.of("RECOMENDADA"), tren("L5", "RETRASOS", 0))), true, "x").estado());
        assertEquals("RETRASOS", FavoritosService.clasificar(RUTA,
                resp(false, it(List.of("RECOMENDADA"), tren("C4", "NORMAL", 7))), true, "x").estado());
        assertEquals("AVISO", FavoritosService.clasificar(RUTA,
                resp(false, it(List.of("RECOMENDADA"), tren("C4", "AVISO", 1))), true, "x").estado());
    }

    @Test
    void soloAndandoNoCuentaComoServicio() {
        var andando = new ItinerarioDTO("p", List.of(), "08:00", "08:20", 20, 0, 20, true, "ALTA", "",
                List.of(new TramoDTO("A_PIE", null, null, null, null, null, null, null, null, null,
                        "08:00", "08:20", 20, 0, 0, List.of(), null, 0, null, null, 1500, List.of())));
        assertEquals("SIN_SERVICIO", FavoritosService.clasificar(RUTA, resp(false, andando), true, "x").estado());
    }

    @Test
    void horaHabitualSoloSiEsPronto() {
        LocalTime ahora = LocalTime.of(7, 0);
        assertEquals(LocalTime.of(8, 0), FavoritosService.horaConsulta(ahora, LocalTime.of(8, 0)));
        assertEquals(ahora, FavoritosService.horaConsulta(ahora, LocalTime.of(18, 0)));
        assertEquals(ahora, FavoritosService.horaConsulta(ahora, LocalTime.of(6, 30)));
        assertEquals(ahora, FavoritosService.horaConsulta(ahora, null));
    }

    @Test
    void diasIdaYVuelta() {
        assertEquals(127, FavoritosService.diasABits(null));
        int laborables = FavoritosService.diasABits(List.of("LUN", "mar", "MIE", "JUE", "VIE"));
        assertEquals(0b11111, laborables);
        assertEquals(List.of("LUN", "MAR", "MIE", "JUE", "VIE"), FavoritosService.diasDesdeBits(laborables));
        assertThrows(RuntimeException.class, () -> FavoritosService.diasABits(List.of("LUNES")));
    }
}
