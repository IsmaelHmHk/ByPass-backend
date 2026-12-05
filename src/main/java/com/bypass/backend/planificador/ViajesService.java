package com.bypass.backend.planificador;

import com.bypass.backend.avisos.AvisosService;
import com.bypass.backend.avisos.AvisosService.Gravedad;
import com.bypass.backend.horario.GeometriaService;
import com.bypass.backend.horario.HorarioDia;
import com.bypass.backend.horario.HorarioService;
import com.bypass.backend.horario.Red;
import com.bypass.backend.planificador.ViajeDTOs.*;
import com.bypass.backend.tiemporeal.EstadoTiempoReal;
import com.bypass.backend.util.Modos;
import com.bypass.backend.util.Texto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * "Quiero ir de aquí a aquí": calcula itinerarios con RAPTOR sobre el horario en memoria,
 * aplicando el tiempo real (Renfe) y los avisos (oficiales y de la comunidad).
 * <p>
 * Modo ByPass: si la mejor ruta usa una línea con una incidencia grave, se repite la
 * búsqueda sin esa línea y se recomienda la alternativa.
 */
@Service
public class ViajesService {

    private static final Pattern COORDENADAS = Pattern.compile("^\\s*(-?\\d{1,3}(?:\\.\\d+)?)\\s*,\\s*(-?\\d{1,3}(?:\\.\\d+)?)\\s*$");
    private static final int PENALIZACION_RETRASOS_SEG = 5 * 60;
    private static final int PENALIZACION_GRAVE_SEG = 20 * 60;
    private static final int COSTE_TRANSBORDO_SEG = 4 * 60;
    private static final int MAX_ITINERARIOS = 5;
    private static final double MAX_SOLO_ANDANDO_M = 2_500;

    private final HorarioService horarios;
    private final EstadoTiempoReal tiempoReal;
    private final AvisosService avisos;
    private final GeometriaService geometria;
    private final double radioAccesoM;
    private final double velocidadPie;
    private final double factorRodeo;
    private final int maxTransbordosDefecto;

    public ViajesService(HorarioService horarios, EstadoTiempoReal tiempoReal, AvisosService avisos,
                         GeometriaService geometria,
                         @Value("${app.planificador.radio-acceso-m:900}") double radioAccesoM,
                         @Value("${app.planificador.velocidad-pie:1.2}") double velocidadPie,
                         @Value("${app.planificador.factor-rodeo:1.3}") double factorRodeo,
                         @Value("${app.planificador.max-transbordos:3}") int maxTransbordos) {
        this.horarios = horarios;
        this.tiempoReal = tiempoReal;
        this.avisos = avisos;
        this.geometria = geometria;
        this.radioAccesoM = radioAccesoM;
        this.velocidadPie = velocidadPie;
        this.factorRodeo = factorRodeo;
        this.maxTransbordosDefecto = maxTransbordos;
    }

    /** Punto de origen o destino: una parada o unas coordenadas. */
    record Punto(Integer parada, String nombre, double lat, double lon) {
        PuntoDTO dto(Red red) {
            return new PuntoDTO(parada != null ? red.paradaId[parada] : null, nombre, lat, lon);
        }
    }

    /** Un resultado de RAPTOR junto con el día en que se calculó. */
    private record Opcion(HorarioDia horario, int desfase, Raptor.Resultado resultado, boolean bypass,
                          boolean afectada, String firma) {}

    /**
     * @param desde  "lat,lon" o id de parada
     * @param hasta  "lat,lon" o id de parada
     * @param fecha  día del viaje (por defecto, hoy)
     * @param hora   hora de salida (por defecto, ahora)
     */
    public ViajesRespuestaDTO planificar(String desde, String hasta, LocalDate fecha, LocalTime hora,
                                         boolean soloAccesible, Integer maxTransbordos) {
        ZonedDateTime ahora = horarios.ahora();
        LocalDate dia = fecha != null ? fecha : ahora.toLocalDate();
        LocalTime horaSalida = hora != null ? hora : ahora.toLocalTime();
        int segundos = horaSalida.toSecondOfDay();
        int maxVehiculos = Math.max(1, Math.min(5, (maxTransbordos != null ? maxTransbordos : maxTransbordosDefecto) + 1));

        Red red = horarios.red();
        Punto origen = resolver(red, desde, "origen");
        Punto destino = resolver(red, hasta, "destino");
        if (origen.parada() != null && origen.parada().equals(destino.parada())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El origen y el destino son la misma parada.");
        }
        Map<Integer, Integer> acceso = accesos(red, origen, soloAccesible, "origen");
        Map<Integer, Integer> egreso = accesos(red, destino, soloAccesible, "destino");

        Map<String, AvisosService.Aviso> peorAviso = avisos.peorPorLinea();

        // Días de servicio a consultar: pasada la medianoche, el de ayer sigue activo (horas >= 24:00)
        List<Object[]> dias = new ArrayList<>();
        dias.add(new Object[]{horarios.horario(dia), 0});
        if (segundos < 4 * 3600) dias.add(new Object[]{horarios.horario(dia.minusDays(1)), 86_400});

        List<Opcion> opciones = new ArrayList<>();
        Set<Integer> lineasGravesUsadas = new HashSet<>();
        for (Object[] d : dias) {
            HorarioDia h = (HorarioDia) d[0];
            int desfase = (Integer) d[1];
            Gravedad[] gravedad = gravedadPorLinea(h.red, peorAviso);
            // 1. La ruta "de siempre", sin tener en cuenta los avisos (para saber si está afectada)
            Gravedad[] sinAvisos = new Gravedad[gravedad.length];
            Arrays.fill(sinAvisos, Gravedad.NORMAL);
            buscarVarias(h, desfase, acceso, egreso, segundos + desfase, maxVehiculos,
                    ajustes(h, sinAvisos, false, soloAccesible), false, gravedad, opciones);
            // 2. Teniendo en cuenta avisos: las líneas con retrasos o incidencias penalizan
            buscarVarias(h, desfase, acceso, egreso, segundos + desfase, maxVehiculos,
                    ajustes(h, gravedad, false, soloAccesible), false, gravedad, opciones);
        }

        // Modo ByPass: si la mejor opción pasa por una línea con incidencia grave, buscar sin ella
        Opcion mejor = opciones.stream().min(Comparator.comparingInt(this::coste)).orElse(null);
        if (mejor != null && mejor.afectada()) {
            for (Object[] d : dias) {
                HorarioDia h = (HorarioDia) d[0];
                Gravedad[] gravedad = gravedadPorLinea(h.red, peorAviso);
                buscarVarias(h, (Integer) d[1], acceso, egreso, segundos + (Integer) d[1], maxVehiculos,
                        ajustes(h, gravedad, true, soloAccesible), true, gravedad, opciones);
            }
            mejor = opciones.stream().min(Comparator.comparingInt(this::coste)).orElse(null);
        }
        // Hay ByPass si alguna opción (la "de siempre") está afectada y recomendamos otra que no lo está
        Opcion afectada = opciones.stream().filter(Opcion::afectada)
                .min(Comparator.comparingInt(o -> o.resultado().llegada() - o.desfase())).orElse(null);
        boolean hayBypass = mejor != null && !mejor.afectada() && afectada != null;
        String mensajeBypass = null;
        if (hayBypass) {
            Gravedad[] gravedad = gravedadPorLinea(afectada.horario().red, peorAviso);
            for (Raptor.Tramo t : afectada.resultado().tramos()) {
                if (t instanceof Raptor.EnVehiculo v) {
                    int linea = afectada.horario().patronLinea[v.patron()];
                    if (gravedad[linea] == Gravedad.GRAVE) lineasGravesUsadas.add(linea);
                }
            }
            Red.LineaInfo li = red.linea[lineasGravesUsadas.iterator().next()];
            AvisosService.Aviso aviso = peorAviso.get(AvisosService.claveFamilia(li.operador(), li.codigo()));
            mensajeBypass = "Incidencia grave en la línea " + (aviso != null && aviso.linea() != null ? aviso.linea() : li.codigo())
                    + (aviso != null && aviso.descripcion() != null ? " (" + aviso.descripcion() + ")" : "")
                    + ". Te proponemos una alternativa que la evita.";
        }

        List<ItinerarioDTO> itinerarios = componer(red, origen, destino, opciones, peorAviso);

        // Si están cerca, ir andando también es una opción
        double distancia = Texto.distanciaMetros(origen.lat(), origen.lon(), destino.lat(), destino.lon());
        if (distancia <= MAX_SOLO_ANDANDO_M) {
            itinerarios = new ArrayList<>(itinerarios);
            itinerarios.add(soloAndando(red, origen, destino, distancia, segundos));
        }

        return new ViajesRespuestaDTO(origen.dto(red), destino.dto(red), dia.toString(),
                hhmm(segundos), hayBypass, mensajeBypass, itinerarios);
    }

    // ------------------------------------------------------------------ búsqueda

    /** La mejor opción a la hora pedida y las de los dos trenes siguientes. */
    private void buscarVarias(HorarioDia h, int desfase, Map<Integer, Integer> acceso, Map<Integer, Integer> egreso,
                              int salida, int maxVehiculos, Raptor.Ajustes aj, boolean bypass,
                              Gravedad[] gravedad, List<Opcion> opciones) {
        Raptor raptor = new Raptor(h, aj);
        int hora = salida;
        for (int intento = 0; intento < 3; intento++) {
            List<Raptor.Resultado> res = raptor.buscar(acceso, egreso, hora, maxVehiculos);
            if (res.isEmpty()) return;
            int siguiente = Raptor.INF;
            for (Raptor.Resultado r : res) {
                String firma = firma(h, r);
                boolean afectada = usaLineaGrave(h, r, gravedad);
                if (opciones.stream().noneMatch(o -> o.firma().equals(firma))) {
                    opciones.add(new Opcion(h, desfase, r, bypass, afectada, firma));
                }
                int primera = r.primeraSalidaEnVehiculo();
                if (primera > 0) {
                    Raptor.Acceso a = (Raptor.Acceso) r.tramos().get(0);
                    siguiente = Math.min(siguiente, primera - a.segundos() + 60);
                }
            }
            if (siguiente >= Raptor.INF || siguiente <= hora) return;
            hora = siguiente;
        }
    }

    private Raptor.Ajustes ajustes(HorarioDia h, Gravedad[] gravedad, boolean bloquearGraves, boolean soloAccesible) {
        Red red = h.red;
        return new Raptor.Ajustes() {
            @Override
            public int retraso(int viaje, int pos) {
                if (h.viajeIntervalo[viaje] > 0) return 0;
                EstadoTiempoReal.ViajeEnVivo v = tiempoReal.viaje(h.viajeIdGtfs[viaje]);
                if (v == null) return 0;
                int parada = h.patronParadas[h.viajePatron[viaje]][pos];
                return Math.max(0, v.retrasoEn(red.paradaId[parada]));
            }

            @Override
            public boolean cancelado(int viaje) {
                if (h.viajeIntervalo[viaje] > 0) return false;
                EstadoTiempoReal.ViajeEnVivo v = tiempoReal.viaje(h.viajeIdGtfs[viaje]);
                return v != null && v.cancelado();
            }

            @Override
            public boolean lineaBloqueada(int linea) {
                return bloquearGraves && gravedad[linea] == Gravedad.GRAVE;
            }

            @Override
            public int penalizacionLinea(int linea) {
                return switch (gravedad[linea]) {
                    case GRAVE -> PENALIZACION_GRAVE_SEG;
                    case RETRASOS -> PENALIZACION_RETRASOS_SEG;
                    default -> 0;
                };
            }

            @Override
            public boolean paradaPermitida(int parada) {
                return !soloAccesible || red.paradaPmr[parada];
            }
        };
    }

    private static Gravedad[] gravedadPorLinea(Red red, Map<String, AvisosService.Aviso> peor) {
        Gravedad[] g = new Gravedad[red.linea.length];
        for (int i = 0; i < g.length; i++) {
            AvisosService.Aviso a = peor.get(AvisosService.claveFamilia(red.linea[i].operador(), red.linea[i].codigo()));
            g[i] = a != null ? a.gravedad() : Gravedad.NORMAL;
        }
        return g;
    }

    private static boolean usaLineaGrave(HorarioDia h, Raptor.Resultado r, Gravedad[] gravedad) {
        for (Raptor.Tramo t : r.tramos()) {
            if (t instanceof Raptor.EnVehiculo v && gravedad[h.patronLinea[v.patron()]] == Gravedad.GRAVE) return true;
        }
        return false;
    }

    /** Coste para ordenar: hora de llegada + castigo por transbordo + castigo enorme si hay incidencia grave. */
    private int coste(Opcion o) {
        Raptor.Resultado r = o.resultado();
        return r.llegada() - o.desfase() + Math.max(0, r.vehiculos() - 1) * COSTE_TRANSBORDO_SEG
                + (o.afectada() ? 3 * 3600 : 0);
    }

    private static String firma(HorarioDia h, Raptor.Resultado r) {
        StringBuilder sb = new StringBuilder();
        for (Raptor.Tramo t : r.tramos()) {
            if (t instanceof Raptor.EnVehiculo v) {
                sb.append(h.red.linea[h.patronLinea[v.patron()]].codigo()).append('@')
                        .append(h.patronParadas[v.patron()][v.posSubida()]).append('>')
                        .append(h.patronParadas[v.patron()][v.posBajada()]).append(';');
            }
        }
        sb.append(r.primeraSalidaEnVehiculo());
        return sb.toString();
    }

    // ------------------------------------------------------------------ composición de la respuesta

    private List<ItinerarioDTO> componer(Red red, Punto origen, Punto destino, List<Opcion> opciones,
                                         Map<String, AvisosService.Aviso> peor) {
        List<Opcion> ordenadas = new ArrayList<>(opciones);
        ordenadas.sort(Comparator.comparingInt(this::coste));
        List<Opcion> elegidas = new ArrayList<>(ordenadas.subList(0, Math.min(MAX_ITINERARIOS, ordenadas.size())));
        if (elegidas.isEmpty()) return List.of();
        Opcion afectada = ordenadas.stream().filter(Opcion::afectada).findFirst().orElse(null);
        if (afectada != null && !elegidas.contains(afectada)) {
            if (elegidas.size() >= MAX_ITINERARIOS) elegidas.remove(elegidas.size() - 1);
            elegidas.add(afectada);
        }

        Opcion masRapida = elegidas.stream().filter(o -> !o.afectada())
                .min(Comparator.comparingInt(o -> o.resultado().llegada() - o.desfase())).orElse(null);
        Opcion menosTransbordos = elegidas.stream().filter(o -> !o.afectada())
                .min(Comparator.comparingInt((Opcion o) -> o.resultado().vehiculos())
                        .thenComparingInt(o -> o.resultado().llegada() - o.desfase())).orElse(null);

        List<ItinerarioDTO> res = new ArrayList<>();
        for (int i = 0; i < elegidas.size(); i++) {
            Opcion o = elegidas.get(i);
            List<String> etiquetas = new ArrayList<>();
            if (i == 0 && !o.afectada()) etiquetas.add("RECOMENDADA");
            if (i == 0 && hayAfectadas(elegidas) && !o.afectada()) etiquetas.add("BYPASS");
            if (o == masRapida) etiquetas.add("MAS_RAPIDA");
            if (o == menosTransbordos && o != masRapida) etiquetas.add("MENOS_TRANSBORDOS");
            if (o.afectada()) etiquetas.add("AFECTADA_INCIDENCIA");
            res.add(itinerario(red, origen, destino, o, etiquetas, peor));
        }
        return res;
    }

    private static boolean hayAfectadas(List<Opcion> opciones) {
        return opciones.stream().anyMatch(Opcion::afectada);
    }

    private ItinerarioDTO itinerario(Red red, Punto origen, Punto destino, Opcion o, List<String> etiquetas,
                                     Map<String, AvisosService.Aviso> peor) {
        HorarioDia h = o.horario();
        List<Raptor.Tramo> tramos = o.resultado().tramos();
        Raptor.Acceso acceso = (Raptor.Acceso) tramos.get(0);
        int primera = o.resultado().primeraSalidaEnVehiculo();
        int t = primera - acceso.segundos(); // salir de casa justo a tiempo
        int inicio = t;
        int andando = 0;
        boolean pmr = true;
        boolean frecuencia = false, retrasos = false, grave = false;
        List<String> lineasUsadas = new ArrayList<>();
        List<TramoDTO> out = new ArrayList<>();

        for (Raptor.Tramo tramo : tramos) {
            switch (tramo) {
                case Raptor.Acceso a -> {
                    boolean mismaParada = origen.parada() != null && origen.parada() == a.parada();
                    if (!mismaParada || a.segundos() > 0) {
                        PuntoDTO desde = origen.dto(red);
                        PuntoDTO hasta = parada(red, a.parada());
                        out.add(pie(desde, hasta, t, a.segundos()));
                        andando += a.segundos();
                    }
                    t += a.segundos();
                }
                case Raptor.APie p -> {
                    int salidaPie = Math.max(t, p.salida());
                    out.add(pie(parada(red, p.desde()), parada(red, p.hasta()), salidaPie, p.segundos()));
                    andando += p.segundos();
                    t = salidaPie + p.segundos();
                }
                case Raptor.EnVehiculo v -> {
                    int[] paradas = h.patronParadas[v.patron()];
                    int lineaIdx = h.patronLinea[v.patron()];
                    Red.LineaInfo li = red.linea[lineaIdx];
                    int viaje = v.viaje();
                    String fuente = h.viajeIntervalo[viaje] > 0 ? "FRECUENCIA" : "PROGRAMADO";
                    int retraso = 0;
                    EstadoTiempoReal.ViajeEnVivo vivo = h.viajeIntervalo[viaje] > 0 ? null
                            : tiempoReal.viaje(h.viajeIdGtfs[viaje]);
                    if (vivo != null) {
                        fuente = "TIEMPO_REAL";
                        retraso = Math.max(0, vivo.retrasoEn(red.paradaId[paradas[v.posSubida()]])) / 60;
                    }
                    AvisosService.Aviso aviso = peor.get(AvisosService.claveFamilia(li.operador(), li.codigo()));
                    String estadoLinea = aviso != null ? aviso.gravedad().name() : "NORMAL";
                    if ("FRECUENCIA".equals(fuente)) frecuencia = true;
                    if (aviso != null && aviso.gravedad() == Gravedad.RETRASOS) retrasos = true;
                    if (aviso != null && aviso.gravedad() == Gravedad.GRAVE) grave = true;
                    if (!red.paradaPmr[paradas[v.posSubida()]] || !red.paradaPmr[paradas[v.posBajada()]]) pmr = false;

                    List<String> intermedias = new ArrayList<>();
                    for (int i = v.posSubida() + 1; i < v.posBajada(); i++) intermedias.add(red.paradaNombre[paradas[i]]);
                    lineasUsadas.add(nombreModo(li.modo()) + " " + li.codigo());

                    out.add(new TramoDTO("TRANSPORTE", li.modo(), li.operador(), li.id(), li.codigo(), li.color(),
                            li.colorTexto(), h.viajeDestino[viaje],
                            parada(red, paradas[v.posSubida()]), parada(red, paradas[v.posBajada()]),
                            hhmm(v.salida()), hhmm(v.llegada()), minutos(v.llegada() - v.salida()),
                            Math.max(0, (v.salida() - t) / 60), v.posBajada() - v.posSubida(), intermedias,
                            fuente, retraso, estadoLinea, h.viajeIdGtfs[viaje], null,
                            geometria.tramo(h, viaje, v.patron(), v.posSubida(), v.posBajada())));
                    t = v.llegada();
                }
                case Raptor.Egreso e -> {
                    boolean mismaParada = destino.parada() != null && destino.parada() == e.parada();
                    if (!mismaParada || e.segundos() > 0) {
                        out.add(pie(parada(red, e.parada()), destino.dto(red), t, e.segundos()));
                        andando += e.segundos();
                    }
                    t += e.segundos();
                }
            }
        }

        int transbordos = Math.max(0, o.resultado().vehiculos() - 1);
        String fiabilidad = grave ? "BAJA" : (frecuencia || retrasos) ? "MEDIA" : "ALTA";
        String resumen = String.join(" → ", lineasUsadas)
                + (transbordos == 0 ? " · directo" : " · " + transbordos + (transbordos == 1 ? " transbordo" : " transbordos"))
                + (retrasos ? " · posibles retrasos" : "")
                + (frecuencia ? " · horario aproximado (frecuencias)" : "");
        return new ItinerarioDTO("v" + Integer.toHexString(o.firma().hashCode()),
                etiquetas, hhmm(inicio), hhmm(t), minutos(t - inicio), transbordos, minutos(andando),
                pmr, fiabilidad, resumen, out);
    }

    private ItinerarioDTO soloAndando(Red red, Punto origen, Punto destino, double distancia, int salida) {
        int seg = (int) Math.ceil(distancia * factorRodeo / velocidadPie);
        TramoDTO tramo = new TramoDTO("A_PIE", "A_PIE", null, null, null, null, null, null,
                origen.dto(red), destino.dto(red), hhmm(salida), hhmm(salida + seg), minutos(seg), 0, 0,
                List.of(), null, 0, "NORMAL", null, (int) Math.round(distancia * factorRodeo),
                GeometriaService.recta(origen.lat(), origen.lon(), destino.lat(), destino.lon()));
        return new ItinerarioDTO("a_pie", List.of("A_PIE"), hhmm(salida), hhmm(salida + seg), minutos(seg),
                0, minutos(seg), true, "ALTA", "Andando · " + Math.round(distancia * factorRodeo) + " m",
                List.of(tramo));
    }

    private TramoDTO pie(PuntoDTO desde, PuntoDTO hasta, int salida, int segundos) {
        double metros = segundos * velocidadPie;
        return new TramoDTO("A_PIE", "A_PIE", null, null, null, null, null, null, desde, hasta,
                hhmm(salida), hhmm(salida + segundos), minutos(segundos), 0, 0, List.of(), null, 0,
                "NORMAL", null, (int) Math.round(metros),
                GeometriaService.recta(desde.latitud(), desde.longitud(), hasta.latitud(), hasta.longitud()));
    }

    private static PuntoDTO parada(Red red, int p) {
        return new PuntoDTO(red.paradaId[p], red.paradaNombre[p], red.lat[p], red.lon[p]);
    }

    // ------------------------------------------------------------------ origen y destino

    Punto resolver(Red red, String texto, String que) {
        if (texto == null || texto.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Falta el " + que + ".");
        }
        Matcher m = COORDENADAS.matcher(texto);
        if (m.matches()) {
            double lat = Double.parseDouble(m.group(1));
            double lon = Double.parseDouble(m.group(2));
            if (Math.abs(lat) > 90 || Math.abs(lon) > 180) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Coordenadas de " + que + " no válidas.");
            }
            return new Punto(null, que.equals("origen") ? "Tu ubicación" : "Destino", lat, lon);
        }
        Integer p = red.parada(texto.trim());
        if (p == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Parada de " + que + " no encontrada: " + texto);
        }
        return new Punto(p, red.paradaNombre[p], red.lat[p], red.lon[p]);
    }

    /** Paradas desde las que se puede empezar (o en las que se puede acabar) y los segundos andando. */
    Map<Integer, Integer> accesos(Red red, Punto punto, boolean soloAccesible, String que) {
        Map<Integer, Integer> res = new HashMap<>();
        if (punto.parada() != null) {
            int p = punto.parada();
            res.put(p, 0);
            int[] dest = red.transbordoDestino[p];
            int[] seg = red.transbordoSegundos[p];
            for (int i = 0; i < dest.length; i++) res.merge(dest[i], seg[i], Math::min);
        } else {
            for (double radio : new double[]{radioAccesoM, radioAccesoM * 2.5}) {
                for (int p : red.cercanas(punto.lat(), punto.lon(), radio)) {
                    double d = Texto.distanciaMetros(punto.lat(), punto.lon(), red.lat[p], red.lon[p]);
                    res.merge(p, (int) Math.ceil(d * factorRodeo / velocidadPie), Math::min);
                }
                if (!res.isEmpty()) break;
            }
        }
        if (soloAccesible) res.keySet().removeIf(p -> !red.paradaPmr[p]);
        if (res.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "No hay paradas de transporte cerca del " + que + ".");
        }
        return res;
    }

    // ------------------------------------------------------------------ formato

    static String hhmm(int segundos) {
        int s = ((segundos % 86_400) + 86_400) % 86_400;
        return String.format("%02d:%02d", s / 3600, (s % 3600) / 60);
    }

    static int minutos(int segundos) {
        return (int) Math.ceil(Math.max(0, segundos) / 60.0);
    }

    static String nombreModo(String modo) {
        return switch (modo) {
            case Modos.CERCANIAS -> "Cercanías";
            case Modos.METRO -> "Metro";
            case Modos.METRO_LIGERO -> "Metro Ligero";
            case Modos.BUS_EMT -> "EMT";
            case Modos.BUS_INTERURBANO -> "Interurbano";
            case Modos.BUS_URBANO -> "Bus";
            default -> "Línea";
        };
    }
}
