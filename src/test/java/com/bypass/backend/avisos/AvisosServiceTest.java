package com.bypass.backend.avisos;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AvisosServiceTest {

    @Test
    void ramalesDeCercaniasCompartenFamilia() {
        assertThat(AvisosService.claveFamilia("RENFE_CERCANIAS", "C4a"))
                .isEqualTo(AvisosService.claveFamilia("RENFE_CERCANIAS", "C-4"))
                .isEqualTo(AvisosService.claveFamilia("RENFE_CERCANIAS", "C4b"));
        assertThat(AvisosService.claveFamilia("RENFE_CERCANIAS", "C10"))
                .isNotEqualTo(AvisosService.claveFamilia("RENFE_CERCANIAS", "C1"));
        // En Metro no se toca: la "R" es una línea propia
        assertThat(AvisosService.claveFamilia("METRO_MADRID", "R")).isEqualTo("METRO_MADRID|R");
    }

    @Test
    void unReporteSinConfirmarNoBloqueaLaLinea() {
        assertThat(AvisosService.gravedad("CORTE_VIA", false)).isEqualTo(AvisosService.Gravedad.RETRASOS);
        assertThat(AvisosService.gravedad("CORTE_VIA", true)).isEqualTo(AvisosService.Gravedad.GRAVE);
        assertThat(AvisosService.gravedad("RETRASO", false)).isEqualTo(AvisosService.Gravedad.AVISO);
    }
}
