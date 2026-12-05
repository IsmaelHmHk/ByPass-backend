package com.bypass.backend.horario;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Trazado que se pinta en el mapa: el shape oficial del GTFS cuando existe y, si no,
 * líneas rectas entre las paradas del recorrido. Puntos como {@code [lon, lat]}.
 */
@Service
public class GeometriaService {

    private final JdbcTemplate jdbc;
    /** trip_id → shape_id (vacío si el viaje no tiene). */
    private final Cache<String, Optional<String>> shapeDeViaje = Caffeine.newBuilder().maximumSize(50_000).build();
    private final Cache<String, Optional<List<double[]>>> shapes = Caffeine.newBuilder().maximumSize(3_000).build();

    public GeometriaService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @EventListener(GtfsImportadoEvent.class)
    public void invalidar() {
        shapeDeViaje.invalidateAll();
        shapes.invalidateAll();
    }

    /** Trozo del recorrido de un viaje entre dos posiciones de su patrón. */
    public List<double[]> tramo(HorarioDia h, int viaje, int patron, int posSubida, int posBajada) {
        int[] paradas = h.patronParadas[patron];
        Red red = h.red;
        double[] desde = punto(red, paradas[posSubida]);
        double[] hasta = punto(red, paradas[posBajada]);
        List<double[]> trazado = trazadoDeViaje(h.viajeIdGtfs[viaje]);
        List<double[]> recorte = trazado != null ? Polilinea.recortar(trazado, desde, hasta) : null;
        if (recorte != null) return redondear(recorte);
        List<double[]> res = new ArrayList<>();
        for (int i = posSubida; i <= posBajada; i++) res.add(punto(red, paradas[i]));
        return res;
    }

    /** Recorrido completo de un patrón (para la vista de línea). */
    public List<double[]> patron(HorarioDia h, int patron) {
        int[] paradas = h.patronParadas[patron];
        return tramo(h, h.patronViajes[patron][0], patron, 0, paradas.length - 1);
    }

    public static List<double[]> recta(double lat1, double lon1, double lat2, double lon2) {
        return List.of(new double[]{r5(lon1), r5(lat1)}, new double[]{r5(lon2), r5(lat2)});
    }

    private List<double[]> trazadoDeViaje(String tripId) {
        Optional<String> shapeId = shapeDeViaje.get(tripId, id -> {
            List<String> r = jdbc.queryForList("SELECT shape_id FROM gtfs_trip WHERE trip_id = ?", String.class, id);
            return r.isEmpty() || r.getFirst() == null ? Optional.empty() : Optional.of(r.getFirst());
        });
        if (shapeId.isEmpty()) return null;
        return shapes.get(shapeId.get(), id -> {
            List<String> r = jdbc.queryForList("SELECT puntos FROM gtfs_shape WHERE shape_id = ?", String.class, id);
            return r.isEmpty() ? Optional.empty() : Optional.of(Polilinea.decodificar(r.getFirst()));
        }).orElse(null);
    }

    private static double[] punto(Red red, int p) {
        return new double[]{r5(red.lon[p]), r5(red.lat[p])};
    }

    private static List<double[]> redondear(List<double[]> pts) {
        List<double[]> res = new ArrayList<>(pts.size());
        for (double[] p : pts) res.add(new double[]{r5(p[0]), r5(p[1])});
        return res;
    }

    private static double r5(double v) {
        return Math.round(v * 1e5) / 1e5;
    }
}
