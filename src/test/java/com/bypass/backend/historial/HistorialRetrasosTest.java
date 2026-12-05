package com.bypass.backend.historial;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HistorialRetrasosTest {

    private static List<int[]> viajes(int... retrasosSeg) {
        List<int[]> l = new ArrayList<>();
        for (int r : retrasosSeg) l.add(new int[]{r, 0});
        return l;
    }

    @Test
    void conPocosViajesNoHayEstadistica() {
        assertNull(HistorialRetrasos.franja(8, viajes(60, 120, 600)));
    }

    @Test
    void calculaRetrasoHabitualConLaMediana() {
        // Un tren muy retrasado no debe disparar el "habitual": la mediana manda
        var f = HistorialRetrasos.franja(8, viajes(0, 60, 240, 240, 300, 360, 3600));
        assertEquals(7, f.viajes());
        assertEquals(4, f.retrasoHabitualMin());
        assertEquals(29, f.pctPuntuales());
        assertEquals(29, f.pctMasDe5Min());
        assertTrue(HistorialRetrasos.resumen(f).contains("unos 4 min"));
    }

    @Test
    void puntualYCanceladosAparte() {
        List<int[]> l = viajes(0, 0, 30, 60, 90, 120);
        l.add(new int[]{0, 1});
        var f = HistorialRetrasos.franja(18, l);
        assertEquals(6, f.viajes());
        assertEquals(1, f.cancelados());
        assertEquals(100, f.pctPuntuales());
        assertTrue(HistorialRetrasos.resumen(f).startsWith("A esta hora suele ir puntual"));
    }

    @Test
    void tipoDeDia() {
        assertEquals(HistorialRetrasos.TipoDia.LABORABLE, HistorialRetrasos.tipoDia(LocalDate.of(2026, 12, 4)));
        assertEquals(HistorialRetrasos.TipoDia.SABADO, HistorialRetrasos.tipoDia(LocalDate.of(2026, 12, 5)));
        assertEquals(HistorialRetrasos.TipoDia.FESTIVO, HistorialRetrasos.tipoDia(LocalDate.of(2026, 12, 6)));
    }
}
