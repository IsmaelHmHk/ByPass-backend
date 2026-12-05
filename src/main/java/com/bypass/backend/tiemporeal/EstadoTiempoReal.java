package com.bypass.backend.tiemporeal;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Estado en vivo de cada viaje según los feeds GTFS-RT (hoy, Renfe Cercanías).
 * La clave es el trip_id con el prefijo de importación (p. ej. "madrid_renfe_1025D75142C10"),
 * el mismo que hay en gtfs_trip, para poder casar el tiempo real con el horario.
 */
@Component
public class EstadoTiempoReal {

    /** Pasado este tiempo sin noticias de un viaje, se vuelve a mostrar el horario programado. */
    static final Duration CADUCIDAD = Duration.ofMinutes(10);

    public record ViajeEnVivo(int retrasoSeg, boolean cancelado, Map<String, Integer> retrasoPorParadaSeg,
                              Instant actualizado) {

        /** Retraso en una parada concreta; si el feed no la detalla, el retraso general del viaje. */
        public int retrasoEn(String idParada) {
            Integer r = retrasoPorParadaSeg != null ? retrasoPorParadaSeg.get(idParada) : null;
            return r != null ? r : retrasoSeg;
        }
    }

    private final Map<String, ViajeEnVivo> viajes = new ConcurrentHashMap<>();
    private volatile Instant ultimaSincronizacion;

    public void actualizar(String tripId, ViajeEnVivo estado) {
        viajes.put(tripId, estado);
    }

    public void marcarSincronizado() {
        ultimaSincronizacion = Instant.now();
        Instant limite = Instant.now().minus(CADUCIDAD);
        viajes.values().removeIf(v -> v.actualizado().isBefore(limite));
    }

    /** Estado del viaje si hay datos recientes; null si no. */
    public ViajeEnVivo viaje(String tripId) {
        ViajeEnVivo v = viajes.get(tripId);
        if (v == null || v.actualizado().isBefore(Instant.now().minus(CADUCIDAD))) return null;
        return v;
    }

    public Instant ultimaSincronizacion() {
        return ultimaSincronizacion;
    }

    public int viajesConDatos() {
        return viajes.size();
    }
}
