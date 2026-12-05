package com.bypass.backend.paradas;

import com.bypass.backend.horario.HorarioDia;
import com.bypass.backend.horario.HorarioService;
import com.bypass.backend.horario.Red;
import com.bypass.backend.llegadas.LlegadaDTO;
import com.bypass.backend.llegadas.LlegadasService;
import com.bypass.backend.util.Texto;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

/** Búsqueda de paradas, paradas cercanas y ficha de una parada. */
@Service
@RequiredArgsConstructor
public class ParadasService {

    private final HorarioService horarios;
    private final LlegadasService llegadas;
    private final JdbcTemplate jdbc;

    public record LineaRef(String idLinea, String codigo, String color, String colorTexto, String modo, String operador) {}

    /** Un "sitio": una parada o varias del mismo intercambiador. */
    public record SitioDTO(
            String idParada,
            String nombre,
            String codigo,
            List<String> modos,
            double latitud,
            double longitud,
            Integer distanciaMetros,
            Integer minutosAndando,
            List<LineaRef> lineas,
            List<String> idsParadas,
            List<LlegadaDTO> proximas
    ) {}

    public record ConexionDTO(String idParada, String nombre, int minutosAndando, boolean accesiblePmr, String descripcion) {}

    public record FichaParadaDTO(
            String idParada,
            String nombre,
            String codigo,
            String modo,
            String operador,
            boolean accesiblePmr,
            double latitud,
            double longitud,
            List<LineaRef> lineas,
            List<SitioDTO> mismoSitio,
            List<ConexionDTO> conexiones
    ) {}

    public record ResultadoBusquedaDTO(List<SitioDTO> paradas, List<LineaRef> lineas) {}

    // ------------------------------------------------------------------ cercanas

    public List<SitioDTO> cercanas(double lat, double lon, double radioM, int limite, boolean conLlegadas) {
        Red red = horarios.red();
        HorarioDia hoy = horarios.horario(horarios.ahora().toLocalDate());
        List<Integer> encontradas = red.cercanas(lat, lon, Math.min(radioM, 5_000));

        // Una entrada por sitio, con la distancia de su parada más cercana
        Map<String, Integer> masCercanaPorGrupo = new HashMap<>();
        Map<Integer, Double> distancia = new HashMap<>();
        for (int p : encontradas) {
            double d = Texto.distanciaMetros(lat, lon, red.lat[p], red.lon[p]);
            distancia.put(p, d);
            masCercanaPorGrupo.merge(red.paradaGrupo[p], p, (a, b) -> distancia.get(a) <= distancia.get(b) ? a : b);
        }
        return masCercanaPorGrupo.values().stream()
                .sorted(Comparator.comparingDouble(distancia::get))
                .limit(Math.max(1, Math.min(limite, 50)))
                .map(p -> {
                    int d = (int) Math.round(distancia.get(p));
                    List<LlegadaDTO> prox = conLlegadas
                            ? llegadas.panel(red.paradaId[p], true, null, 4).llegadas()
                            : List.of();
                    return sitio(red, hoy, p, d, prox);
                })
                .toList();
    }

    // ------------------------------------------------------------------ en zona (mapa)

    /** Punto ligero para pintar en el mapa: una entrada por sitio (Sol = 1 punto). */
    public record PuntoMapaDTO(String idParada, String nombre, List<String> modos, double latitud, double longitud) {}

    public List<PuntoMapaDTO> enZona(double minLat, double minLon, double maxLat, double maxLon, int limite) {
        if (maxLat - minLat > 0.25 || maxLon - minLon > 0.35) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Zona demasiado grande: acerca el mapa.");
        }
        Red red = horarios.red();
        Map<String, PuntoMapaDTO> porGrupo = new LinkedHashMap<>();
        for (int p : red.enRecuadro(minLat, minLon, maxLat, maxLon, 5_000)) {
            String grupo = red.paradaGrupo[p];
            if (porGrupo.containsKey(grupo)) continue;
            int[] g = red.grupoDe(p);
            List<String> modos = Arrays.stream(g).mapToObj(i -> red.paradaModo[i]).distinct().sorted().toList();
            // El punto del sitio: su parada "principal" (la que da nombre al grupo)
            int principal = red.parada(grupo) != null ? red.parada(grupo) : p;
            porGrupo.put(grupo, new PuntoMapaDTO(red.paradaId[principal], red.paradaNombre[principal], modos,
                    red.lat[principal], red.lon[principal]));
            if (porGrupo.size() >= limite) break;
        }
        return new ArrayList<>(porGrupo.values());
    }

    // ------------------------------------------------------------------ buscar

    public ResultadoBusquedaDTO buscar(String q, int limite) {
        String consulta = Texto.normalizar(q);
        if (consulta.length() < 2) return new ResultadoBusquedaDTO(List.of(), List.of());
        Red red = horarios.red();
        HorarioDia hoy = horarios.horario(horarios.ahora().toLocalDate());
        String[] palabras = consulta.split(" ");

        // Paradas: por nombre (todas las palabras) o por código de poste exacto
        Map<String, int[]> mejorPorGrupo = new HashMap<>(); // grupo -> {parada, puntuación}
        for (int p = 0; p < red.numParadas; p++) {
            String nombre = red.paradaNombreNorm[p];
            int puntos = -1;
            if (red.paradaCodigo[p] != null && Texto.normalizar(red.paradaCodigo[p]).equals(consulta)) {
                puntos = 1_000;
            } else if (contieneTodas(nombre, palabras)) {
                puntos = nombre.equals(consulta) ? 500 : nombre.startsWith(consulta) ? 300 : 100;
                puntos -= Math.min(90, nombre.length());
            }
            if (puntos < 0) continue;
            int[] actual = mejorPorGrupo.get(red.paradaGrupo[p]);
            if (actual == null || puntos > actual[1]) mejorPorGrupo.put(red.paradaGrupo[p], new int[]{p, puntos});
        }
        List<SitioDTO> paradas = mejorPorGrupo.values().stream()
                .sorted(Comparator.comparingInt((int[] a) -> -a[1]))
                .limit(Math.max(1, Math.min(limite, 30)))
                .map(a -> sitio(red, hoy, a[0], null, List.of()))
                .toList();

        // Líneas: por código ("c4", "79", "l5") o por nombre
        String codigo = consulta.replace(" ", "").toUpperCase().replaceFirst("^L(?=\\d)", "");
        Map<String, LineaRef> lineas = new LinkedHashMap<>();
        for (Red.LineaInfo li : red.linea) {
            String cod = li.codigo().replace("-", "").toUpperCase();
            boolean coincide = cod.equals(codigo) || (codigo.length() >= 2 && cod.startsWith(codigo))
                    || contieneTodas(Texto.normalizar(li.nombre()), palabras);
            if (coincide) {
                lineas.putIfAbsent(li.operador() + "|" + li.codigo(), ref(li));
            }
        }
        return new ResultadoBusquedaDTO(paradas, lineas.values().stream().limit(10).toList());
    }

    // ------------------------------------------------------------------ ficha

    public FichaParadaDTO ficha(String idParada) {
        Red red = horarios.red();
        Integer p = red.parada(idParada);
        if (p == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Parada no encontrada: " + idParada);
        HorarioDia hoy = horarios.horario(horarios.ahora().toLocalDate());

        List<SitioDTO> hermanas = new ArrayList<>();
        for (int h : red.grupoDe(p)) {
            if (h != p) hermanas.add(sitio(red, hoy, h, null, List.of()));
        }
        List<ConexionDTO> conexiones = jdbc.query("""
                SELECT ie.id_estacion_destino, e.nombre, ie.minutos_caminando, ie.accesible_pmr, ie.descripcion_paso
                FROM intercambiador_enlace ie
                JOIN estacion e ON e.id_estacion = ie.id_estacion_destino
                WHERE ie.id_estacion_origen = ?
                ORDER BY ie.minutos_caminando
                """, (rs, i) -> new ConexionDTO(rs.getString(1), Texto.bonito(rs.getString(2)), rs.getInt(3),
                rs.getBoolean(4), rs.getString(5)), idParada);

        return new FichaParadaDTO(red.paradaId[p], red.paradaNombre[p], red.paradaCodigo[p], red.paradaModo[p],
                red.paradaOperador[p], red.paradaPmr[p], red.lat[p], red.lon[p],
                lineasDe(red, hoy, new int[]{p}), hermanas, conexiones);
    }

    // ------------------------------------------------------------------ ayudas

    private SitioDTO sitio(Red red, HorarioDia hoy, int p, Integer distancia, List<LlegadaDTO> proximas) {
        int[] grupo = red.grupoDe(p);
        List<String> modos = Arrays.stream(grupo).mapToObj(i -> red.paradaModo[i]).distinct().sorted().toList();
        List<String> ids = Arrays.stream(grupo).mapToObj(i -> red.paradaId[i]).toList();
        Integer andando = distancia == null ? null : (int) Math.max(1, Math.ceil(distancia * 1.3 / 1.2 / 60));
        return new SitioDTO(red.paradaId[p], red.paradaNombre[p], red.paradaCodigo[p], modos,
                red.lat[p], red.lon[p], distancia, andando, lineasDe(red, hoy, grupo), ids, proximas);
    }

    static List<LineaRef> lineasDe(Red red, HorarioDia hoy, int[] paradas) {
        Map<String, LineaRef> res = new TreeMap<>();
        for (int p : paradas) {
            for (int l : hoy.paradaLineas[p]) {
                Red.LineaInfo li = red.linea[l];
                res.putIfAbsent(li.modo() + "|" + String.format("%5s", li.codigo()) + "|" + li.operador(), ref(li));
            }
        }
        return new ArrayList<>(res.values());
    }

    static LineaRef ref(Red.LineaInfo li) {
        return new LineaRef(li.id(), li.codigo(), li.color(), li.colorTexto(), li.modo(), li.operador());
    }

    private static boolean contieneTodas(String texto, String[] palabras) {
        for (String w : palabras) if (!texto.contains(w)) return false;
        return true;
    }
}
