package com.bypass.backend.horario;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PolilineaTest {

    @Test
    void codificaComoGoogle() {
        // Ejemplo de la documentación de Google: (38.5,-120.2), (40.7,-120.95), (43.252,-126.453)
        List<double[]> pts = List.of(new double[]{-120.2, 38.5}, new double[]{-120.95, 40.7}, new double[]{-126.453, 43.252});
        String cod = Polilinea.codificar(pts);
        assertEquals("_p~iF~ps|U_ulLnnqC_mqNvxq`@", cod);
        List<double[]> vuelta = Polilinea.decodificar(cod);
        assertEquals(3, vuelta.size());
        assertArrayEquals(new double[]{-126.453, 43.252}, vuelta.get(2), 1e-9);
    }

    @Test
    void recortaEntreDosParadasAunqueLaLineaVuelvaAPasar() {
        // Trazado en U: sale de A, va al este y vuelve pasando de nuevo cerca de A
        List<double[]> t = List.of(
                new double[]{-3.700, 40.400}, new double[]{-3.690, 40.400}, new double[]{-3.680, 40.400},
                new double[]{-3.680, 40.401}, new double[]{-3.690, 40.401}, new double[]{-3.6999, 40.4011});
        double[] subida = {-3.690, 40.4001};
        double[] bajada = {-3.6995, 40.4012};
        List<double[]> r = Polilinea.recortar(t, subida, bajada);
        assertNotNull(r);
        assertArrayEquals(subida, r.getFirst());
        assertArrayEquals(bajada, r.getLast());
        // Pasa por la vuelta de la U, no corta por el principio
        assertTrue(r.stream().anyMatch(p -> p[0] == -3.680));
    }

    @Test
    void sinRecorteSiElTrazadoNoPasaPorLaParada() {
        List<double[]> t = List.of(new double[]{-3.70, 40.40}, new double[]{-3.69, 40.40});
        assertNull(Polilinea.recortar(t, new double[]{-3.70, 40.40}, new double[]{-3.60, 40.50}));
    }
}
