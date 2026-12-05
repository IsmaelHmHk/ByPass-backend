package com.bypass.backend.llegadas;

import com.bypass.backend.avisos.AvisosService;
import com.bypass.backend.horario.HorarioDia;
import com.bypass.backend.horario.HorarioService;
import com.bypass.backend.horario.Red;
import com.bypass.backend.tiemporeal.EstadoTiempoReal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LlegadasServiceTest {

    static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    static final LocalDate HOY = LocalDate.of(2026, 12, 7);

    HorarioService horarios = mock(HorarioService.class);
    AvisosService avisos = mock(AvisosService.class);
    EstadoTiempoReal tiempoReal = new EstadoTiempoReal();
    LlegadasService servicio;
    Red red;

    @BeforeEach
    void preparar() {
        red = new Red(
                List.of(new Red.ParadaInput("renfe_sol", "Sol", "18101", "CERCANIAS", "RENFE", "g_sol", true, 40.4169, -3.7035),
                        new Red.ParadaInput("metro_sol", "SOL", "12", "METRO", "METRO", "g_sol", true, 40.4168, -3.7033),
                        new Red.ParadaInput("renfe_cham", "Chamartín", "17000", "CERCANIAS", "RENFE", "g_cham", true, 40.4721, -3.6826),
                        new Red.ParadaInput("metro_tribunal", "TRIBUNAL", "20", "METRO", "METRO", "g_tri", true, 40.4262, -3.7012)),
                List.of(new Red.LineaInfo("c4", "C4", "Parla - Chamartín", "RENFE", "CERCANIAS", "#2C2A86", "#FFFFFF"),
                        new Red.LineaInfo("m1", "1", "Pinar - Valdecarros", "METRO", "METRO", "#2DBEF0", "#FFFFFF")),
                List.of(), 0, 1.2, 1.3);
        int sol = red.parada("renfe_sol"), cham = red.parada("renfe_cham");
        int msol = red.parada("metro_sol"), tri = red.parada("metro_tribunal");
        // C4 a las 10:00 y 10:20; Metro 1 cada 5 min entre 10:00 y 10:30
        HorarioDia hoy = new HorarioDia(HOY, red, List.of(
                new HorarioDia.ViajeInput("t1000", 0, "Chamartín", new int[]{sol, cham}, new int[]{36000, 36600}, new int[]{36000, 36600}, 0),
                new HorarioDia.ViajeInput("t1020", 0, "Chamartín", new int[]{sol, cham}, new int[]{37200, 37800}, new int[]{37200, 37800}, 0),
                new HorarioDia.ViajeInput("m", 1, "Pinar de Chamartín", new int[]{msol, tri}, new int[]{36300, 36420}, new int[]{36300, 36420}, 300)));
        // Ayer: un tren a las 24:10 (00:10 de hoy en el día de servicio de ayer)
        HorarioDia ayer = new HorarioDia(HOY.minusDays(1), red, List.of(
                new HorarioDia.ViajeInput("noche", 0, "Chamartín", new int[]{sol, cham}, new int[]{87000, 87600}, new int[]{87000, 87600}, 0)));
        when(horarios.red()).thenReturn(red);
        when(horarios.horario(HOY)).thenReturn(hoy);
        when(horarios.horario(HOY.minusDays(1))).thenReturn(ayer);
        when(horarios.horario(HOY.plusDays(1))).thenReturn(new HorarioDia(HOY.plusDays(1), red, List.of()));
        when(avisos.peorPorLinea()).thenReturn(Map.of());
        when(avisos.activos()).thenReturn(List.of());
        servicio = new LlegadasService(horarios, tiempoReal, avisos, List.of(), 1);
    }

    @Test
    void panelAgrupaCercaniasYMetroDelMismoSitio() {
        var panel = servicio.calcular("renfe_sol", true, null, 10, ZonedDateTime.of(HOY.atTime(9, 58), MADRID));
        assertThat(panel.paradasIncluidas()).extracting(PanelLlegadasDTO.ParadaRef::idParada)
                .containsExactlyInAnyOrder("renfe_sol", "metro_sol");
        LlegadaDTO primera = panel.llegadas().get(0);
        assertThat(primera.linea()).isEqualTo("C4");
        assertThat(primera.minutos()).isEqualTo(2);
        assertThat(primera.fuente()).isEqualTo("PROGRAMADO");
        assertThat(panel.llegadas()).anySatisfy(l -> {
            assertThat(l.linea()).isEqualTo("1");
            assertThat(l.fuente()).isEqualTo("FRECUENCIA");
            assertThat(l.cadaMin()).isEqualTo(5);
        });
    }

    @Test
    void retrasoEnVivoPorTrenNoAfectaAlSiguiente() {
        tiempoReal.actualizar("t1000", new EstadoTiempoReal.ViajeEnVivo(420, false, Map.of(), Instant.now()));
        var panel = servicio.calcular("renfe_sol", false, "C-4", 10, ZonedDateTime.of(HOY.atTime(10, 3), MADRID));
        // El de las 10:00 sale a las 10:07 (aún no ha pasado); el de las 10:20 va en hora
        assertThat(panel.llegadas()).hasSize(2);
        assertThat(panel.llegadas().get(0)).satisfies(l -> {
            assertThat(l.hora()).isEqualTo("10:07");
            assertThat(l.horaProgramada()).isEqualTo("10:00");
            assertThat(l.retrasoMin()).isEqualTo(7);
            assertThat(l.estado()).isEqualTo("RETRASADO");
            assertThat(l.fuente()).isEqualTo("TIEMPO_REAL");
        });
        assertThat(panel.llegadas().get(1)).satisfies(l -> {
            assertThat(l.hora()).isEqualTo("10:20");
            assertThat(l.fuente()).isEqualTo("PROGRAMADO");
        });
    }

    @Test
    void trenSuprimidoSeMarca() {
        tiempoReal.actualizar("t1020", new EstadoTiempoReal.ViajeEnVivo(0, true, Map.of(), Instant.now()));
        var panel = servicio.calcular("renfe_sol", false, null, 10, ZonedDateTime.of(HOY.atTime(10, 10), MADRID));
        assertThat(panel.llegadas()).singleElement().satisfies(l -> assertThat(l.estado()).isEqualTo("SUPRIMIDO"));
    }

    @Test
    void despuesDeMedianocheSaleElTrenDelDiaDeServicioAnterior() {
        var panel = servicio.calcular("renfe_sol", false, null, 10, ZonedDateTime.of(HOY.atTime(0, 5), MADRID));
        assertThat(panel.llegadas()).first().satisfies(l -> {
            assertThat(l.hora()).isEqualTo("00:10");
            assertThat(l.minutos()).isEqualTo(5);
        });
    }
}
