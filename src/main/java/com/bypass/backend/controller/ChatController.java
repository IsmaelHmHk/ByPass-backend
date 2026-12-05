package com.bypass.backend.controller;

import com.bypass.backend.comunidad.ChatLineaService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Chat por línea. Leer es público; escribir, denunciar y borrar necesita sesión
 * (vale la anónima de {@code POST /api/v1/auth/anonimo}).
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Validated
public class ChatController {

    private final ChatLineaService chat;

    public record NuevoMensaje(
            @NotBlank @Size(max = 400) String texto,
            @Pattern(regexp = ParadaController.ID) String idParada) {}

    public record Denuncia(@NotBlank @Size(max = 20) String motivo) {}

    @GetMapping("/lineas/{idLinea}/chat")
    public ChatLineaService.ChatLineaDTO listar(
            @PathVariable @Pattern(regexp = ParadaController.ID) String idLinea,
            @RequestParam(required = false) @Min(1) Long antesDe,
            @RequestParam(defaultValue = "30") @Min(1) @Max(100) int limite,
            Authentication auth) {
        return chat.listar(idLinea, antesDe, limite, Sesion.idUsuarioOpcional(auth));
    }

    /** Server-Sent Events: eventos {@code mensaje} y {@code oculto} de esa línea. */
    @GetMapping(value = "/lineas/{idLinea}/chat/en-vivo", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter enVivo(@PathVariable @Pattern(regexp = ParadaController.ID) String idLinea) {
        return chat.enVivo(idLinea);
    }

    @PostMapping("/lineas/{idLinea}/chat")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('VIAJERO', 'MODERADOR', 'ADMIN')")
    public ChatLineaService.MensajeDTO publicar(
            @PathVariable @Pattern(regexp = ParadaController.ID) String idLinea,
            @Valid @RequestBody NuevoMensaje req,
            Authentication auth) {
        return chat.publicar(Sesion.idUsuario(auth), idLinea, req.texto(), req.idParada());
    }

    @PostMapping("/chat/mensajes/{idMensaje}/denunciar")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAnyRole('VIAJERO', 'MODERADOR', 'ADMIN')")
    public void denunciar(@PathVariable long idMensaje, @Valid @RequestBody Denuncia req, Authentication auth) {
        chat.denunciar(Sesion.idUsuario(auth), idMensaje, req.motivo());
    }

    @DeleteMapping("/chat/mensajes/{idMensaje}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAnyRole('VIAJERO', 'MODERADOR', 'ADMIN')")
    public void borrar(@PathVariable long idMensaje, Authentication auth) {
        chat.retirar(Sesion.idUsuario(auth), Sesion.esModerador(auth), idMensaje);
    }
}
