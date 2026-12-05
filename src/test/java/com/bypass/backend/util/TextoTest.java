package com.bypass.backend.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TextoTest {

    @Test
    void normalizaTildesYMayusculas() {
        assertThat(Texto.normalizar("  Príncipe   Pío ")).isEqualTo("principe pio");
    }

    @Test
    void nombreBaseQuitaRuido() {
        assertThat(Texto.nombreBase("Madrid - Sol (Cercanías)")).isEqualTo("sol");
        assertThat(Texto.nombreBase("SOL")).isEqualTo("sol");
    }

    @Test
    void bonitoSoloCambiaNombresEnMayusculas() {
        assertThat(Texto.bonito("PUERTA DEL SUR")).isEqualTo("Puerta del Sur");
        assertThat(Texto.bonito("Nuevos Ministerios")).isEqualTo("Nuevos Ministerios");
    }

    @Test
    void modoDesdeOperador() {
        assertThat(Modos.desdeOperador("RENFE_CERCANIAS", null)).isEqualTo(Modos.CERCANIAS);
        assertThat(Modos.desdeOperador("METRO_LIGERO", null)).isEqualTo(Modos.METRO_LIGERO);
        assertThat(Modos.desdeOperador("EMT_MADRID", 3)).isEqualTo(Modos.BUS_EMT);
        assertThat(Modos.desdeOperador("OTRO", 1)).isEqualTo(Modos.METRO);
    }
}
