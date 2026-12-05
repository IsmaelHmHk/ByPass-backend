package com.bypass.backend.controller;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;

/** Lectura del usuario autenticado (el filtro JWT guarda su id como principal). */
final class Sesion {

    private Sesion() {}

    static long idUsuario(Authentication auth) {
        Long id = idUsuarioOpcional(auth);
        if (id == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Necesitas iniciar sesión.");
        return id;
    }

    /** En rutas públicas: el id si viene un token válido, si no null. */
    static Long idUsuarioOpcional(Authentication auth) {
        return auth != null && auth.getPrincipal() instanceof Long id ? id : null;
    }

    static boolean esModerador(Authentication auth) {
        return auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_MODERADOR".equals(a.getAuthority()) || "ROLE_ADMIN".equals(a.getAuthority()));
    }
}
