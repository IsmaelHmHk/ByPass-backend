package com.bypass.backend.controller;

import com.bypass.backend.favoritos.FavoritosService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Paradas y rutas guardadas del usuario (vale la sesión anónima). */
@RestController
@RequestMapping("/api/v1/favoritos")
@RequiredArgsConstructor
@Validated
@PreAuthorize("hasAnyRole('VIAJERO', 'MODERADOR', 'ADMIN')")
public class FavoritosController {

    private final FavoritosService favoritos;

    public record AliasRequest(@Size(max = 40) String alias) {}

    // ------------------------------------------------------------------ paradas

    @GetMapping("/paradas")
    public List<FavoritosService.ParadaFavoritaDTO> paradas(
            @RequestParam(defaultValue = "true") boolean llegadas, Authentication auth) {
        return favoritos.paradas(Sesion.idUsuario(auth), llegadas);
    }

    @PutMapping("/paradas/{idParada}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void guardarParada(@PathVariable @Pattern(regexp = ParadaController.ID) String idParada,
                              @Valid @RequestBody(required = false) AliasRequest req, Authentication auth) {
        favoritos.guardarParada(Sesion.idUsuario(auth), idParada, req != null ? req.alias() : null);
    }

    @DeleteMapping("/paradas/{idParada}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void borrarParada(@PathVariable @Pattern(regexp = ParadaController.ID) String idParada, Authentication auth) {
        favoritos.borrarParada(Sesion.idUsuario(auth), idParada);
    }

    // ------------------------------------------------------------------ rutas

    @GetMapping("/rutas")
    public List<FavoritosService.RutaGuardadaDTO> rutas(Authentication auth) {
        return favoritos.rutas(Sesion.idUsuario(auth));
    }

    /** Estado de cada ruta guardada ahora mismo: OK, AVISO, RETRASOS, ALTERADO (con alternativa)... */
    @GetMapping("/rutas/estado")
    public List<FavoritosService.EstadoRutaDTO> estado(Authentication auth) {
        return favoritos.estadoRutas(Sesion.idUsuario(auth));
    }

    @PostMapping("/rutas")
    @ResponseStatus(HttpStatus.CREATED)
    public FavoritosService.RutaGuardadaDTO crear(@Valid @RequestBody FavoritosService.RutaRequest req, Authentication auth) {
        return favoritos.crearRuta(Sesion.idUsuario(auth), req);
    }

    @PutMapping("/rutas/{idRuta}")
    public FavoritosService.RutaGuardadaDTO actualizar(@PathVariable long idRuta,
                                                       @Valid @RequestBody FavoritosService.RutaRequest req,
                                                       Authentication auth) {
        return favoritos.actualizarRuta(Sesion.idUsuario(auth), idRuta, req);
    }

    @DeleteMapping("/rutas/{idRuta}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void borrar(@PathVariable long idRuta, Authentication auth) {
        favoritos.borrarRuta(Sesion.idUsuario(auth), idRuta);
    }
}
