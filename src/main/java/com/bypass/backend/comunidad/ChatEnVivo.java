package com.bypass.backend.comunidad;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Conexiones abiertas (Server-Sent Events) de quienes tienen el chat de una línea en pantalla.
 * Eventos: {@code mensaje} (nuevo), {@code oculto} (id de un mensaje retirado) y un comentario
 * cada 25 s para que los proxies no corten la conexión.
 */
@Component
public class ChatEnVivo {

    private static final Logger log = LoggerFactory.getLogger(ChatEnVivo.class);
    private static final long DURACION_MS = 30 * 60 * 1000L;
    private static final int MAX_CONEXIONES = 5_000;

    private final Map<String, Set<SseEmitter>> porLinea = new ConcurrentHashMap<>();
    private final AtomicInteger total = new AtomicInteger();

    public SseEmitter suscribir(String claveLinea) {
        if (total.get() >= MAX_CONEXIONES) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Demasiadas conexiones abiertas, prueba en un momento.");
        }
        SseEmitter emisor = new SseEmitter(DURACION_MS);
        // compute/computeIfPresent son atómicos por clave: no se pierde un alta mientras se vacía el set
        porLinea.compute(claveLinea, (k, s) -> {
            Set<SseEmitter> set = s != null ? s : new CopyOnWriteArraySet<>();
            set.add(emisor);
            return set;
        });
        total.incrementAndGet();
        Runnable quitar = () -> quitar(claveLinea, emisor);
        emisor.onCompletion(quitar);
        emisor.onTimeout(() -> { quitar.run(); emisor.complete(); });
        emisor.onError(e -> quitar.run());
        try {
            emisor.send(SseEmitter.event().name("conectado").data(claveLinea));
        } catch (IOException e) {
            quitar.run();
        }
        return emisor;
    }

    public void publicar(String claveLinea, String evento, Object datos) {
        Set<SseEmitter> emisores = porLinea.get(claveLinea);
        if (emisores == null) return;
        for (SseEmitter e : emisores) {
            try {
                e.send(SseEmitter.event().name(evento).data(datos));
            } catch (IOException | IllegalStateException ex) {
                quitar(claveLinea, e);
            }
        }
    }

    public int conectados(String claveLinea) {
        Set<SseEmitter> s = porLinea.get(claveLinea);
        return s == null ? 0 : s.size();
    }

    @Scheduled(fixedDelay = 25_000, initialDelay = 25_000)
    public void latido() {
        porLinea.forEach((clave, emisores) -> {
            for (SseEmitter e : emisores) {
                try {
                    e.send(SseEmitter.event().comment("ping"));
                } catch (IOException | IllegalStateException ex) {
                    quitar(clave, e);
                }
            }
        });
    }

    private void quitar(String clave, SseEmitter emisor) {
        boolean[] quitado = {false};
        porLinea.computeIfPresent(clave, (k, s) -> {
            quitado[0] = s.remove(emisor);
            return s.isEmpty() ? null : s;
        });
        if (quitado[0]) {
            total.decrementAndGet();
            log.debug("Chat {}: conexión cerrada ({} abiertas)", clave, total.get());
        }
    }
}
