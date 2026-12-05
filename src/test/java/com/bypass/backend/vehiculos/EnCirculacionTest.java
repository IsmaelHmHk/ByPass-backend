package com.bypass.backend.vehiculos;

import com.bypass.backend.horario.HorarioDia;
import com.bypass.backend.horario.Red;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EnCirculacionTest {

    static final int H8 = 8 * 3600;

    /** Una línea A0 ─ A1 ─ A2 ─ A3, 5 min entre paradas y 1 min parado en cada una; un tren a las 8:00. */
    HorarioDia horario() {
        List<Red.ParadaInput> p = List.of(parada("A0", 40.00), parada("A1", 40.05), parada("A2", 40.10), parada("A3", 40.15));
        Red red = new Red(p, List.of(new Red.LineaInfo("A", "A", "Línea A", "OP", "METRO", "#ff0000", "#ffffff")),
                List.of(), 0, 1.2, 1.3);
        int[] ll = {H8, H8 + 360, H8 + 720, H8 + 1080};
        int[] sa = {H8, H8 + 420, H8 + 780, H8 + 1080};
        return new HorarioDia(LocalDate.of(2026, 12, 7), red,
                List.of(new HorarioDia.ViajeInput("T1", 0, "A3", new int[]{0, 1, 2, 3}, ll, sa, 0)));
    }

    static Red.ParadaInput parada(String id, double lat) {
        return new Red.ParadaInput(id, id, id, "METRO", "OP", id, true, lat, -3.0);
    }

    @Test
    void antesDeSalirYDespuesDeLlegarNoEstaEnCirculacion() {
        HorarioDia h = horario();
        assertThat(EnCirculacion.en(h, H8 - 1, id -> 0)).isEmpty();
        assertThat(EnCirculacion.en(h, H8 + 1080, id -> 0)).isEmpty();
    }

    @Test
    void entreParadasDiceLaUltimaPorLaQueHaPasado() {
        HorarioDia h = horario();
        assertThat(EnCirculacion.en(h, H8 + 10, id -> 0)).singleElement().extracting(EnCirculacion.Posicion::parada).isEqualTo(0);
        // Parado en A1 (llega 8:06, sale 8:07)
        assertThat(EnCirculacion.en(h, H8 + 380, id -> 0)).singleElement().extracting(EnCirculacion.Posicion::parada).isEqualTo(1);
        // Entre A2 y A3
        assertThat(EnCirculacion.en(h, H8 + 1000, id -> 0)).singleElement().extracting(EnCirculacion.Posicion::parada).isEqualTo(2);
    }

    @Test
    void conRetrasoVaPorDetrasDelHorarioYSigueCirculandoAunqueYaTendriaQueHaberLlegado() {
        HorarioDia h = horario();
        // 8:07 con 5 min de retraso: va como si fueran las 8:02 (entre A0 y A1)
        var pos = EnCirculacion.en(h, H8 + 420, id -> 300);
        assertThat(pos).singleElement().satisfies(p -> {
            assertThat(p.parada()).isEqualTo(0);
            assertThat(p.retrasoSeg()).isEqualTo(300);
        });
        assertThat(EnCirculacion.en(h, H8 + 1100, id -> 300)).hasSize(1);
    }

    @Test
    void unTrenSuprimidoNoSale() {
        assertThat(EnCirculacion.en(horario(), H8 + 100, id -> EnCirculacion.SUPRIMIDO)).isEmpty();
    }
}
