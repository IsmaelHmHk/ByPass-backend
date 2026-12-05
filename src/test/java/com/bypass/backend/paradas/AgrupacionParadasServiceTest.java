package com.bypass.backend.paradas;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AgrupacionParadasServiceTest {

    @Test
    void solCercaniasYMetroSonElMismoSitio() {
        var paradas = List.of(
                new AgrupacionParadasService.ParadaGeo("renfe_sol", "Sol", 40.4169, -3.7035, null),
                new AgrupacionParadasService.ParadaGeo("metro_sol_l1", "SOL", 40.4168, -3.7033, null),
                new AgrupacionParadasService.ParadaGeo("metro_sol_l3", "SOL", 40.4170, -3.7038, null),
                new AgrupacionParadasService.ParadaGeo("metro_opera", "OPERA", 40.4180, -3.7090, null));
        var g = AgrupacionParadasService.agrupar(paradas, List.of());
        assertThat(g.get("renfe_sol")).isEqualTo(g.get("metro_sol_l1")).isEqualTo(g.get("metro_sol_l3"));
        assertThat(g.get("metro_opera")).isNotEqualTo(g.get("renfe_sol"));
    }

    @Test
    void mismoNombreLejosNoSeAgrupa() {
        var paradas = List.of(
                new AgrupacionParadasService.ParadaGeo("a", "Iglesia", 40.40, -3.70, null),
                new AgrupacionParadasService.ParadaGeo("b", "Iglesia", 40.50, -3.80, null));
        var g = AgrupacionParadasService.agrupar(paradas, List.of());
        assertThat(g.get("a")).isNotEqualTo(g.get("b"));
    }

    @Test
    void enlaceDeIntercambiadorYEstacionPadreAgrupan() {
        var paradas = List.of(
                new AgrupacionParadasService.ParadaGeo("renfe_atocha", "Madrid - Atocha Cercanías", 40.4065, -3.6908, null),
                new AgrupacionParadasService.ParadaGeo("metro_atocha_renfe", "ATOCHA RENFE", 40.4060, -3.6890, null),
                new AgrupacionParadasService.ParadaGeo("anden1", "Anden 1", 40.0, -3.0, "est_x"),
                new AgrupacionParadasService.ParadaGeo("anden2", "Anden 2", 40.0, -3.0, "est_x"));
        var g = AgrupacionParadasService.agrupar(paradas,
                List.<String[]>of(new String[]{"renfe_atocha", "metro_atocha_renfe"}));
        assertThat(g.get("renfe_atocha")).isEqualTo(g.get("metro_atocha_renfe"));
        assertThat(g.get("anden1")).isEqualTo(g.get("anden2"));
    }
}
