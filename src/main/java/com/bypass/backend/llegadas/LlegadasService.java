package com.bypass.backend.llegadas;

import com.bypass.backend.avisos.AvisosService;
import com.bypass.backend.horario.HorarioDia;
import com.bypass.backend.horario.HorarioService;
import com.bypass.backend.horario.Red;
import com.bypass.backend.tiemporeal.EstadoTiempoReal;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.*;

/**
 * Panel de llegadas "tipo Adif" para cualquier parada: Cercanías, Metro, y en cuanto se
 * importen sus GTFS, EMT, Metro Ligero e interurbanos.
 * <p>
 * Cada salida indica de dónde sale el dato:
 * <ul>
 *   <li>{@code TIEMPO_REAL}: horario corregido con el retraso que publica el operador.</li>
 *   <li>{@code PROGRAMADO}: horario oficial, sin datos en vivo.</li>
 *   <li>{@code FRECUENCIA}: el operador solo publica "un tren cada X min" (Metro): es una estimación.</li>
 * </ul>
 * La interfaz {@link FuenteLlegadas} permite añadir más adelante conectores con APIs en vivo
 * (EMT MobilityLabs, CRTM...) sin tocar este servicio.
 */
@Service
public class LlegadasService {

    /** Un tren con retraso puede aparecer aunque su hora programada ya haya pasado. */
    private static final int VENTANA_ATRAS_SEG = 45 * 60;
    private static final int VENTANA_ADELANTE_SEG = 3 * 3600;
    private static final int MAX_POR_LINEA_Y_DESTINO = 3;

    private final HorarioService horarios;
    private final EstadoTiempoReal tiempoReal;
    private final AvisosService avisos;
    private final List<FuenteLlegadas> fuentesExtra;
    private final Cache<String, PanelLlegadasDTO> cache;

    public LlegadasService(HorarioService horarios, EstadoTiempoReal tiempoReal, AvisosService avisos,
                           List<FuenteLlegadas> fuentesExtra,
                           @Value("${app.llegadas.cache-segundos:20}") int cacheSegundos) {
        this.horarios = horarios;
        this.tiempoReal = tiempoReal;
        this.avisos = avisos;
        this.fuentesExtra = fuentesExtra;
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofSeconds(Math.max(1, cacheSegundos)))
                .maximumSize(5_000)
                .build();
    }

    /**
     * @param idParada  cualquier parada; con {@code agrupar} se incluyen las del mismo sitio
     *                  (en "Sol" salen Cercanías y las tres líneas de Metro).
     * @param linea     filtra por código de línea ("C4", "79", "1"...). Opcional.
     */
    public PanelLlegadasDTO panel(String idParada, boolean agrupar, String linea, int limite) {
        int lim = Math.max(1, Math.min(limite, 60));
        String clave = idParada + "|" + agrupar + "|" + (linea == null ? "" : linea) + "|" + lim;
        return cache.get(clave, k -> calcular(idParada, agrupar, linea, lim, horarios.ahora()));
    }

    PanelLlegadasDTO calcular(String idParada, boolean agrupar, String filtroLinea, int limite, ZonedDateTime ahora) {
        Red red = horarios.red();
        Integer parada = red.parada(idParada);
        if (parada == null) {
            PanelLlegadasDTO soloVivo = soloEnVivo(idParada, filtroLinea, limite, ahora);
            if (soloVivo != null) return soloVivo;
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Parada no encontrada: " + idParada);
        }
        int[] paradas = agrupar ? red.grupoDe(parada) : new int[]{parada};
        String filtro = filtroLinea == null || filtroLinea.isBlank() ? null : normalizarLinea(filtroLinea);

        LocalDate hoy = ahora.toLocalDate();
        int segundosHoy = ahora.toLocalTime().toSecondOfDay();
        List<LlegadaDTO> candidatas = new ArrayList<>();
        // El día de servicio de ayer sigue vivo pasada la medianoche (horas >= 24:00)
        recoger(horarios.horario(hoy.minusDays(1)), paradas, segundosHoy + 86_400, filtro, candidatas);
        recoger(horarios.horario(hoy), paradas, segundosHoy, filtro, candidatas);

        for (FuenteLlegadas fuente : fuentesExtra) {
            for (int p : paradas) {
                if (fuente.soporta(red.paradaId[p], red.paradaOperador[p])) {
                    candidatas = fuente.combinar(red.paradaId[p], candidatas, ahora);
                }
            }
        }

        candidatas.sort(Comparator.comparingInt(LlegadaDTO::minutos)
                .thenComparing(LlegadaDTO::hora));

        Map<String, Integer> porLineaDestino = new HashMap<>();
        List<LlegadaDTO> salida = new ArrayList<>();
        for (LlegadaDTO l : candidatas) {
            String k = l.idParada() + "|" + l.linea() + "|" + l.destino();
            if (porLineaDestino.merge(k, 1, Integer::sum) > MAX_POR_LINEA_Y_DESTINO) continue;
            salida.add(l);
            if (salida.size() >= limite) break;
        }

        List<PanelLlegadasDTO.ParadaRef> incluidas = new ArrayList<>();
        for (int p : paradas) {
            incluidas.add(new PanelLlegadasDTO.ParadaRef(red.paradaId[p], red.paradaNombre[p],
                    red.paradaCodigo[p], red.paradaModo[p], red.paradaOperador[p]));
        }

        return new PanelLlegadasDTO(
                red.paradaId[parada],
                red.paradaNombre[parada],
                incluidas,
                ahora.toOffsetDateTime(),
                tiempoReal.ultimaSincronizacion() != null ? tiempoReal.ultimaSincronizacion().toString() : null,
                salida,
                avisosDeLineas(salida));
    }

    /** Parada sin horario (no está en ningún GTFS) pero con llegadas en vivo de alguna fuente. */
    private PanelLlegadasDTO soloEnVivo(String idParada, String filtroLinea, int limite, ZonedDateTime ahora) {
        for (FuenteLlegadas fuente : fuentesExtra) {
            PanelLlegadasDTO.ParadaRef ref = fuente.paradaSinHorario(idParada);
            if (ref == null) continue;
            String filtro = filtroLinea == null || filtroLinea.isBlank() ? null : normalizarLinea(filtroLinea);
            List<LlegadaDTO> llegadas = fuente.combinar(idParada, new ArrayList<>(), ahora).stream()
                    .filter(l -> filtro == null || normalizarLinea(l.linea()).equals(filtro))
                    .sorted(Comparator.comparingInt(LlegadaDTO::minutos))
                    .limit(limite)
                    .toList();
            return new PanelLlegadasDTO(idParada, ref.nombre(), List.of(ref), ahora.toOffsetDateTime(),
                    null, llegadas, avisosDeLineas(llegadas));
        }
        return null;
    }

    private void recoger(HorarioDia h, int[] paradas, int ahoraSeg, String filtro, List<LlegadaDTO> salida) {
        Red red = h.red;
        Map<String, AvisosService.Aviso> peor = avisos.peorPorLinea();
        for (int p : paradas) {
            int desde = h.primeraSalidaDesde(p, ahoraSeg - VENTANA_ATRAS_SEG);
            int[] horas = h.salidaHora[p];
            for (int k = desde; k < horas.length && horas[k] <= ahoraSeg + VENTANA_ADELANTE_SEG; k++) {
                int viaje = h.salidaViaje[p][k];
                Red.LineaInfo li = red.linea[h.viajeLinea[viaje]];
                if (filtro != null && !normalizarLinea(li.codigo()).equals(filtro)) continue;

                int programada = horas[k];
                int intervalo = h.viajeIntervalo[viaje];
                String fuente = intervalo > 0 ? "FRECUENCIA" : "PROGRAMADO";
                int retraso = 0;
                String estado = "EN_HORA";

                EstadoTiempoReal.ViajeEnVivo vivo = intervalo > 0 ? null : tiempoReal.viaje(h.viajeIdGtfs[viaje]);
                if (vivo != null) {
                    fuente = "TIEMPO_REAL";
                    retraso = Math.max(0, vivo.retrasoEn(red.paradaId[p]));
                    if (vivo.cancelado()) estado = "SUPRIMIDO";
                    else if (retraso >= 180) estado = "RETRASADO";
                }
                int real = programada + retraso;
                if (real < ahoraSeg - 30) continue; // ya ha salido
                if (vivo == null && programada < ahoraSeg - 30) continue;

                AvisosService.Aviso aviso = peor.get(AvisosService.claveFamilia(li.operador(), li.codigo()));
                salida.add(new LlegadaDTO(
                        red.paradaId[p],
                        red.paradaNombre[p],
                        li.id(),
                        li.codigo(),
                        li.color(),
                        li.colorTexto(),
                        li.modo(),
                        li.operador(),
                        h.viajeDestino[viaje],
                        Math.max(0, (real - ahoraSeg) / 60),
                        hhmm(real),
                        hhmm(programada),
                        retraso / 60,
                        fuente,
                        estado,
                        intervalo > 0 ? Math.max(1, Math.round(intervalo / 60f)) : null,
                        aviso != null ? aviso.gravedad().name() : "NORMAL",
                        h.viajeIdGtfs[viaje]));
            }
        }
    }

    private List<AvisosService.Aviso> avisosDeLineas(List<LlegadaDTO> llegadas) {
        Set<String> claves = new HashSet<>();
        for (LlegadaDTO l : llegadas) claves.add(AvisosService.claveFamilia(l.operador(), l.linea()));
        return avisos.activos().stream()
                .filter(a -> a.linea() != null && claves.contains(AvisosService.claveFamilia(a.operador(), a.linea())))
                .toList();
    }

    static String normalizarLinea(String codigo) {
        return codigo.replace("-", "").replace(" ", "").toUpperCase().replaceFirst("^L(?=\\d)", "");
    }

    static String hhmm(int segundos) {
        int s = ((segundos % 86_400) + 86_400) % 86_400;
        return String.format("%02d:%02d", s / 3600, (s % 3600) / 60);
    }
}
