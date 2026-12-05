package com.bypass.backend.planificador;

import com.bypass.backend.horario.HorarioDia;
import com.bypass.backend.horario.Red;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Red de juguete (paradas lejos entre sí para que no haya transbordos andando salvo los declarados):
 *
 *   Línea A:  A0 ─ A1 ─ A2 ─ A3          (cada 10 min, 5 min entre paradas)
 *   Línea B:        B0 ─ B1               (B0 está en el mismo sitio que A1: enlace de 2 min)
 *   Línea C:  A0 ────────────── B1        (directa pero lenta: 40 min)
 */
class RaptorTest {

    static final int H8 = 8 * 3600;

    Red red() {
        List<Red.ParadaInput> p = List.of(
                parada("A0", 40.00, -3.00), parada("A1", 40.05, -3.00), parada("A2", 40.10, -3.00),
                parada("A3", 40.15, -3.00), parada("B0", 40.0501, -3.0001), parada("B1", 40.05, -3.10));
        List<Red.LineaInfo> l = List.of(
                new Red.LineaInfo("A", "A", "Línea A", "OP", "METRO", "#000000", "#FFFFFF"),
                new Red.LineaInfo("B", "B", "Línea B", "OP", "METRO", "#000000", "#FFFFFF"),
                new Red.LineaInfo("C", "C", "Línea C", "OP", "BUS_EMT", "#000000", "#FFFFFF"));
        // Radio de transbordo 0: solo cuenta el enlace declarado A1 <-> B0
        return new Red(p, l, List.of(new Red.EnlaceInput("A1", "B0", 120), new Red.EnlaceInput("B0", "A1", 120)),
                0, 1.2, 1.3);
    }

    static Red.ParadaInput parada(String id, double lat, double lon) {
        return new Red.ParadaInput(id, id, id, "METRO", "OP", id, true, lat, lon);
    }

    HorarioDia horario(Red red) {
        List<HorarioDia.ViajeInput> v = new ArrayList<>();
        int a0 = red.parada("A0"), a1 = red.parada("A1"), a2 = red.parada("A2"), a3 = red.parada("A3");
        int b0 = red.parada("B0"), b1 = red.parada("B1");
        for (int t = H8; t < H8 + 3600; t += 600) {
            v.add(viaje("A" + t, 0, new int[]{a0, a1, a2, a3}, t, 300));
            v.add(viaje("B" + t, 1, new int[]{b0, b1}, t + 120, 300));
        }
        v.add(viaje("C1", 2, new int[]{a0, b1}, H8, 2400));
        return new HorarioDia(LocalDate.of(2026, 12, 7), red, v);
    }

    static HorarioDia.ViajeInput viaje(String id, int linea, int[] paradas, int salida, int tramo) {
        int[] ll = new int[paradas.length];
        int[] sa = new int[paradas.length];
        for (int i = 0; i < paradas.length; i++) {
            ll[i] = salida + i * tramo;
            sa[i] = ll[i];
        }
        return new HorarioDia.ViajeInput(id, linea, "destino", paradas, ll, sa, 0);
    }

    @Test
    void viajeDirectoEnUnaLinea() {
        Red red = red();
        HorarioDia h = horario(red);
        var res = new Raptor(h, Raptor.Ajustes.NINGUNO)
                .buscar(Map.of(red.parada("A0"), 0), Map.of(red.parada("A3"), 0), H8 - 60, 3);
        assertThat(res).hasSize(1);
        assertThat(res.get(0).vehiculos()).isEqualTo(1);
        assertThat(res.get(0).llegada()).isEqualTo(H8 + 900);
    }

    @Test
    void transbordoMasRapidoQueLaDirectaLenta() {
        Red red = red();
        HorarioDia h = horario(red);
        var res = new Raptor(h, Raptor.Ajustes.NINGUNO)
                .buscar(Map.of(red.parada("A0"), 0), Map.of(red.parada("B1"), 0), H8 - 60, 3);
        // Ronda 1: el C (40 min). Ronda 2: A + andar 2 min + B, llega antes → dos opciones de Pareto
        assertThat(res).hasSize(2);
        assertThat(res.get(0).vehiculos()).isEqualTo(1);
        assertThat(res.get(0).llegada()).isEqualTo(H8 + 2400);
        Raptor.Resultado conTransbordo = res.get(1);
        assertThat(conTransbordo.vehiculos()).isEqualTo(2);
        // A sale 8:00, llega a A1 8:05, andando 2 min → 8:07, el B sale 8:12 y llega 8:17
        assertThat(conTransbordo.llegada()).isEqualTo(H8 + 1020);
        assertThat(conTransbordo.tramos()).hasExactlyElementsOfTypes(
                Raptor.Acceso.class, Raptor.EnVehiculo.class, Raptor.APie.class,
                Raptor.EnVehiculo.class, Raptor.Egreso.class);
    }

    @Test
    void lineaBloqueadaSeEvita() {
        Red red = red();
        HorarioDia h = horario(red);
        int lineaB = red.linea("B");
        var aj = new Raptor.Ajustes() {
            @Override public boolean lineaBloqueada(int linea) { return linea == lineaB; }
        };
        var res = new Raptor(h, aj)
                .buscar(Map.of(red.parada("A0"), 0), Map.of(red.parada("B1"), 0), H8 - 60, 3);
        assertThat(res).hasSize(1);
        assertThat(res.get(0).llegada()).isEqualTo(H8 + 2400); // solo queda el C
    }

    @Test
    void retrasoEnVivoHacePerderElEnlace() {
        Red red = red();
        HorarioDia h = horario(red);
        // El A de las 8:00 va 6 min tarde: llega a A1 8:11 + 2 min andando = 8:13, pierde el B de 8:12
        var aj = new Raptor.Ajustes() {
            @Override public int retraso(int viaje, int pos) {
                return h.viajeIdGtfs[viaje].equals("A" + H8) ? 360 : 0;
            }
        };
        var res = new Raptor(h, aj)
                .buscar(Map.of(red.parada("A0"), 0), Map.of(red.parada("B1"), 0), H8 - 60, 3);
        Raptor.Resultado conTransbordo = res.get(res.size() - 1);
        assertThat(conTransbordo.vehiculos()).isEqualTo(2);
        // Siguiente B: sale de B0 a las 8:22 y llega a B1 a las 8:27
        assertThat(conTransbordo.llegada()).isEqualTo(H8 + 27 * 60);
    }

    @Test
    void trenCanceladoNoSeCoge() {
        Red red = red();
        HorarioDia h = horario(red);
        var aj = new Raptor.Ajustes() {
            @Override public boolean cancelado(int viaje) { return h.viajeIdGtfs[viaje].equals("A" + H8); }
        };
        var res = new Raptor(h, aj)
                .buscar(Map.of(red.parada("A0"), 0), Map.of(red.parada("A3"), 0), H8 - 60, 3);
        assertThat(res.get(0).llegada()).isEqualTo(H8 + 600 + 900); // el siguiente, 10 min después
    }
}
