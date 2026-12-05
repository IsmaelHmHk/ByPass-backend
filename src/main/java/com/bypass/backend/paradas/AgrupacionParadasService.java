package com.bypass.backend.paradas;

import com.bypass.backend.horario.GtfsImportadoEvent;
import com.bypass.backend.horario.HorarioService;
import com.bypass.backend.util.Texto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.*;

/**
 * Agrupa las paradas que para el viajero son "el mismo sitio": el andén de Cercanías
 * de Sol y los andenes de las líneas 1, 2 y 3 de Metro en Sol, por ejemplo.
 * <p>
 * Dos paradas van al mismo grupo si:
 * <ul>
 *   <li>comparten estación padre en el GTFS (parent_station), o</li>
 *   <li>tienen el mismo nombre base y están a menos de {@value #RADIO_MISMO_NOMBRE_M} m, o</li>
 *   <li>están unidas por un enlace de intercambiador.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgrupacionParadasService {

    static final double RADIO_MISMO_NOMBRE_M = 350;

    private final JdbcTemplate jdbc;
    private final HorarioService horarios;

    @EventListener(ApplicationReadyEvent.class)
    public void alArrancar() {
        Integer sinGrupo = jdbc.queryForObject("SELECT COUNT(*) FROM estacion WHERE grupo IS NULL", Integer.class);
        if (sinGrupo != null && sinGrupo > 0) {
            recalcular();
        }
        horarios.precargar();
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void alImportar(GtfsImportadoEvent evento) {
        recalcular();
    }

    @Transactional
    public synchronized void recalcular() {
        List<ParadaGeo> paradas = jdbc.query(
                "SELECT id_estacion, nombre, latitud, longitud, id_estacion_padre FROM estacion",
                (rs, i) -> new ParadaGeo(rs.getString(1), rs.getString(2),
                        rs.getDouble(3), rs.getDouble(4), rs.getString(5)));
        List<String[]> enlaces = jdbc.query(
                "SELECT id_estacion_origen, id_estacion_destino FROM intercambiador_enlace",
                (rs, i) -> new String[]{rs.getString(1), rs.getString(2)});

        Map<String, String> grupos = agrupar(paradas, enlaces);

        List<Object[]> filas = new ArrayList<>(paradas.size());
        for (ParadaGeo p : paradas) {
            filas.add(new Object[]{grupos.get(p.id()), Texto.normalizar(p.nombre()), p.id()});
        }
        jdbc.batchUpdate("UPDATE estacion SET grupo = ?, nombre_normalizado = ? WHERE id_estacion = ?", filas);
        log.info("Paradas agrupadas: {} paradas en {} sitios", paradas.size(), new HashSet<>(grupos.values()).size());
        horarios.invalidar(); // la red en memoria lleva los grupos: hay que recargarla
    }

    /** Lógica pura (sin BD) para poder probarla. Devuelve id de parada → id de grupo. */
    static Map<String, String> agrupar(List<ParadaGeo> paradas, List<String[]> enlaces) {
        Map<String, Integer> indice = new HashMap<>();
        for (int i = 0; i < paradas.size(); i++) indice.put(paradas.get(i).id(), i);
        int[] padre = new int[paradas.size()];
        for (int i = 0; i < padre.length; i++) padre[i] = i;

        // 1. Misma estación padre
        Map<String, Integer> porPadre = new HashMap<>();
        for (int i = 0; i < paradas.size(); i++) {
            String p = paradas.get(i).padre();
            if (p == null) continue;
            Integer otro = porPadre.putIfAbsent(p, i);
            if (otro != null) unir(padre, i, otro);
            Integer elPadre = indice.get(p);
            if (elPadre != null) unir(padre, i, elPadre);
        }

        // 2. Mismo nombre base y cerca
        Map<String, List<Integer>> porNombre = new HashMap<>();
        for (int i = 0; i < paradas.size(); i++) {
            String base = Texto.nombreBase(paradas.get(i).nombre());
            if (!base.isEmpty()) porNombre.computeIfAbsent(base, k -> new ArrayList<>()).add(i);
        }
        for (List<Integer> mismos : porNombre.values()) {
            for (int a = 0; a < mismos.size(); a++) {
                for (int b = a + 1; b < mismos.size(); b++) {
                    ParadaGeo pa = paradas.get(mismos.get(a));
                    ParadaGeo pb = paradas.get(mismos.get(b));
                    if (Texto.distanciaMetros(pa.lat(), pa.lon(), pb.lat(), pb.lon()) <= RADIO_MISMO_NOMBRE_M) {
                        unir(padre, mismos.get(a), mismos.get(b));
                    }
                }
            }
        }

        // 3. Enlaces de intercambiador
        for (String[] e : enlaces) {
            Integer a = indice.get(e[0]);
            Integer b = indice.get(e[1]);
            if (a != null && b != null) unir(padre, a, b);
        }

        // Id de grupo estable: el menor id de parada del grupo
        Map<Integer, String> nombreGrupo = new HashMap<>();
        for (int i = 0; i < paradas.size(); i++) {
            int raiz = raiz(padre, i);
            String id = paradas.get(i).id();
            nombreGrupo.merge(raiz, id, (x, y) -> x.compareTo(y) <= 0 ? x : y);
        }
        Map<String, String> resultado = new HashMap<>();
        for (int i = 0; i < paradas.size(); i++) {
            resultado.put(paradas.get(i).id(), nombreGrupo.get(raiz(padre, i)));
        }
        return resultado;
    }

    private static int raiz(int[] padre, int i) {
        while (padre[i] != i) {
            padre[i] = padre[padre[i]];
            i = padre[i];
        }
        return i;
    }

    private static void unir(int[] padre, int a, int b) {
        int ra = raiz(padre, a);
        int rb = raiz(padre, b);
        if (ra != rb) padre[ra] = rb;
    }

    record ParadaGeo(String id, String nombre, double lat, double lon, String padre) {}
}
