package com.bypass.backend.entity;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;

/**
 * Una parada física: andén de Cercanías, andén de Metro, poste de autobús...
 * Las paradas que forman un mismo sitio para el viajero (p. ej. "Sol" Cercanías y
 * los andenes de Metro de Sol) comparten {@link #grupo}.
 */
@Entity
@Table(name = "estacion")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class Estacion {

    @Id
    @Column(name = "id_estacion", length = 64)
    private String idEstacion;

    @Column(nullable = false, length = 160)
    private String nombre;

    @Column(nullable = false, precision = 10, scale = 7)
    private BigDecimal latitud;

    @Column(nullable = false, precision = 10, scale = 7)
    private BigDecimal longitud;

    @Column(nullable = false, length = 50)
    @Builder.Default
    private String nucleo = "MADRID";

    @Column(name = "tiene_enlace_metro", nullable = false)
    @Builder.Default
    private Boolean tieneEnlaceMetro = false;

    /** Código que el viajero ve en el poste o en la web del operador. */
    @Column(name = "codigo_parada", length = 32)
    private String codigoParada;

    @Builder.Default
    @Column(name = "accesible_pmr", nullable = false)
    private Boolean accesiblePmr = true;

    @Column(name = "tiene_enlace_bus", nullable = false)
    @Builder.Default
    private Boolean tieneEnlaceBus = false;

    @Column(nullable = false, length = 50)
    private String operador;

    @Column(nullable = false, length = 20)
    private String modo;

    @Column(name = "id_estacion_padre", length = 64)
    private String idEstacionPadre;

    @Column(length = 64)
    private String grupo;

    @Column(name = "nombre_normalizado", length = 160)
    private String nombreNormalizado;
}
