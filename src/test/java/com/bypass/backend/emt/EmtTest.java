package com.bypass.backend.emt;

import com.bypass.backend.llegadas.LlegadaDTO;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Contra un servidor falso que contesta como la API de EMT MobilityLabs. */
class EmtTest {

    private HttpServer servidor;
    private final AtomicInteger logins = new AtomicInteger();
    private final AtomicInteger llamadas = new AtomicInteger();
    private final List<String> cabeceras = new ArrayList<>();
    private volatile boolean tokenCaducado = false;

    private static final String LLEGADAS = """
            {"code":"00","description":"Data recovered OK","data":[{"Arrive":[
              {"line":"27","stop":"72","isHead":"False","destination":"PLAZA CASTILLA","deviation":0,"bus":5530,
               "geometry":{"type":"Point","coordinates":[-3.6922,40.4232]},"estimateArrive":335,"DistanceBus":1255,"positionTypeBus":"0"},
              {"line":"150","stop":"72","isHead":"False","destination":"VIRGEN DEL CORTIJO","deviation":0,"bus":8012,
               "geometry":{"type":"Point","coordinates":[-3.70,40.41]},"estimateArrive":999999,"DistanceBus":6000,"positionTypeBus":"0"}
            ],"StopInfo":[],"ExtraInfo":[],"Incident":{}}]}""";

    private static final String PARADAS = """
            {"code":"00","data":[
              {"node":"72","name":"CIBELES-CASA DE AMERICA","lines":["27/1","150/2","27/2"],"wifi":"0",
               "geometry":{"type":"Point","coordinates":[-3.6924,40.4198]}},
              {"node":"1","name":"Avenida Valdemarín-Blanca de Castilla","lines":["161/1"],
               "geometry":{"type":"Point","coordinates":[-3.7706,40.4704]}},
              {"node":"999","name":"ROTA","geometry":{"type":"Point","coordinates":[0,0]}}
            ]}""";

    @BeforeEach
    void arrancar() throws Exception {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/v2/mobilitylabs/user/login/", ex -> {
            logins.incrementAndGet();
            cabeceras.add(ex.getRequestHeaders().getFirst("X-ClientId") + "|" + ex.getRequestHeaders().getFirst("passKey"));
            tokenCaducado = false;
            responder(ex, """
                    {"code":"01","description":"Token xx extended","data":[{"accessToken":"tok-%d","tokenSecExpiration":86399}]}"""
                    .formatted(logins.get()));
        });
        servidor.createContext("/v2/transport/busemtmad/stops/72/arrives/", ex -> {
            llamadas.incrementAndGet();
            if (tokenCaducado) {
                responder(ex, "{\"code\":\"80\",\"description\":\"Error, token not found\"}");
                return;
            }
            assertTrue(ex.getRequestHeaders().getFirst("accessToken").startsWith("tok-"));
            responder(ex, LLEGADAS);
        });
        servidor.createContext("/v1/transport/busemtmad/stops/list/", ex -> responder(ex, PARADAS));
        servidor.start();
    }

    private static void responder(com.sun.net.httpserver.HttpExchange ex, String cuerpo) throws java.io.IOException {
        ex.getRequestBody().readAllBytes();
        byte[] b = cuerpo.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(200, b.length);
        ex.getResponseBody().write(b);
        ex.close();
    }

    @AfterEach
    void parar() {
        servidor.stop(0);
    }

    private EmtCliente cliente(String id, String key) {
        return new EmtCliente("http://127.0.0.1:" + servidor.getAddress().getPort(), id, key, "", "", Clock.systemUTC());
    }

    @Test
    void sinCredencialesNoHaceNada() {
        EmtCliente c = cliente("", "");
        assertFalse(c.activo());
        assertTrue(c.llegadas("72").isEmpty());
        assertEquals(0, logins.get());
    }

    @Test
    void llegadasEnVivoConTokenReutilizadoYRenovado() {
        EmtCliente c = cliente("mi-app", "mi-clave");
        EmtLlegadas emt = new EmtLlegadas(c, new EmtParadas(c, null));
        ZonedDateTime ahora = ZonedDateTime.of(2026, 12, 5, 9, 0, 0, 0, ZoneId.of("Europe/Madrid"));

        List<LlegadaDTO> ls = emt.combinar("EMT_72", List.of(), ahora);
        assertEquals(2, ls.size());
        LlegadaDTO l = ls.get(0);
        assertEquals("27", l.linea());
        assertEquals("Plaza Castilla", l.destino());
        assertEquals(5, l.minutos());
        assertEquals("09:05", l.hora());
        assertEquals("TIEMPO_REAL", l.fuente());
        assertEquals("BUS_EMT", l.modo());
        assertEquals(21, ls.get(1).minutos(), "999999 = más de 20 min");
        assertEquals("Virgen del Cortijo", ls.get(1).destino());
        assertEquals(List.of("mi-app|mi-clave"), cabeceras);

        // Segunda llamada al cliente: mismo token, sin volver a iniciar sesión
        assertTrue(c.llegadas("72").isPresent());
        assertEquals(1, logins.get());

        // La API dice que el token ha caducado: pide otro y reintenta
        tokenCaducado = true;
        assertTrue(c.llegadas("72").isPresent());
        assertEquals(2, logins.get());
    }

    @Test
    void sustituyeElHorarioDeEsaParadaYCacheaLaRespuesta() {
        EmtCliente c = cliente("a", "b");
        EmtLlegadas emt = new EmtLlegadas(c, new EmtParadas(c, null));
        ZonedDateTime ahora = ZonedDateTime.now(ZoneId.of("Europe/Madrid"));
        LlegadaDTO programada = new LlegadaDTO("EMT_72", "Cibeles", "x", "27", null, null, "BUS_EMT", "EMT_MADRID",
                "Plaza Castilla", 3, "09:03", "09:03", 0, "PROGRAMADO", "EN_HORA", null, "NORMAL", "t1");
        LlegadaDTO otra = new LlegadaDTO("METRO_1", "Banco", "y", "2", null, null, "METRO", "METRO_MADRID",
                "Las Rosas", 2, "09:02", "09:02", 0, "FRECUENCIA", "EN_HORA", 4, "NORMAL", "t2");

        assertTrue(emt.soporta("EMT_72", "EMT_MADRID"));
        assertFalse(emt.soporta("METRO_1", "METRO_MADRID"));
        List<LlegadaDTO> ls = emt.combinar("EMT_72", List.of(programada, otra), ahora);
        assertEquals(3, ls.size());
        assertTrue(ls.contains(otra));
        assertFalse(ls.contains(programada));
        emt.combinar("EMT_72", List.of(), ahora);
        assertEquals(1, llamadas.get(), "la segunda vez sale de la caché");
        assertNotNull(emt.paradaSinHorario("EMT_72"));
        assertNull(emt.paradaSinHorario("METRO_1"));
        var gtfs = emt.paradaSinHorario("madrid_emt_72");
        assertNotNull(gtfs, "también las paradas del GTFS de EMT");
        assertEquals("72", gtfs.codigo());
    }

    @Test
    void leeLaListaDeParadas() {
        var ps = EmtParadas.leer(JsonMapper.builder().build().readTree(PARADAS));
        assertEquals(2, ps.size(), "la de coordenadas a cero se descarta");
        assertEquals("72", ps.get(0).codigo());
        assertEquals("Cibeles-Casa de America", ps.get(0).nombre());
        assertEquals(List.of("27", "150"), ps.get(0).lineas());
        assertEquals(40.4198, ps.get(0).lat(), 1e-9);
        assertEquals("Avenida Valdemarín-Blanca de Castilla", ps.get(1).nombre(), "lo que ya viene bien escrito no se toca");
    }
}
