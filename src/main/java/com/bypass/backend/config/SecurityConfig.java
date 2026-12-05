package com.bypass.backend.config;

import com.bypass.backend.security.JwtAuthenticationFilter;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.XXssProtectionHeaderWriter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    /** Origen principal del frontend (se mantiene por compatibilidad con despliegues que ya lo fijan). */
    @Value("${app.cors.allowed-origin:http://localhost:5173}")
    private String allowedOrigin;

    /**
     * Más orígenes permitidos, separados por comas; admiten comodines (p. ej. las URL de Vercel,
     * que cambian en cada despliegue de prueba). Se suman al principal.
     */
    @Value("${app.cors.origenes-extra:https://*bypass-frontend*.vercel.app,http://localhost:5173,http://localhost:4173,http://localhost:3000}")
    private String origenesExtra;

    @Value("${app.swagger.enabled:true}")
    private boolean swaggerEnabled;

    private final JwtAuthenticationFilter jwtAuthFilter;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.disable()) // API Stateless con Bearer JWT + Cookie SameSite=Strict
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, authException) -> {
                            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            response.setCharacterEncoding("UTF-8");
                            response.getWriter().write("{\"status\":401,\"error\":\"No autorizado. Inicia sesión.\"}");
                        })
                )
                .headers(headers -> headers
                        .frameOptions(frame -> frame.deny())
                        .xssProtection(xss -> xss.headerValue(XXssProtectionHeaderWriter.HeaderValue.ENABLED_MODE_BLOCK))
                        .contentSecurityPolicy(csp -> csp.policyDirectives(
                                // Web de pruebas: mapa con teselas de OpenFreeMap (y OSM de respaldo)
                                "default-src 'self'; script-src 'self'; style-src 'self'; "
                                + "img-src 'self' data: blob: https://tiles.openfreemap.org https://tile.openstreetmap.org; "
                                + "connect-src 'self' https://tiles.openfreemap.org https://tile.openstreetmap.org; "
                                + "worker-src 'self' blob:; child-src blob:; frame-ancestors 'none';"))
                        .httpStrictTransportSecurity(hsts -> hsts.includeSubDomains(true).maxAgeInSeconds(31536000))
                )
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class)
                .authorizeHttpRequests(auth -> {
                    // Web de pruebas (estáticos)
                    auth.requestMatchers(HttpMethod.GET, "/", "/index.html", "/web/**", "/vendor/**",
                            "/manifest.json", "/favicon.ico", "/error").permitAll();
                    auth.requestMatchers("/api/v1/catalogo/**",
                            "/api/v1/rutas/**").permitAll();
                    // Consultas públicas de la app (no requieren cuenta)
                    auth.requestMatchers(HttpMethod.GET,
                            "/api/v1/paradas/**",
                            "/api/v1/buscar",
                            "/api/v1/lineas/**",
                            "/api/v1/viajes",
                            "/api/v1/vehiculos",
                            "/api/v1/avisos",
                            "/api/v1/estado",
                            "/api/v1/estado/salud"
                    ).permitAll();
                    auth.requestMatchers(HttpMethod.POST, "/api/v1/auth/**").permitAll();
                    auth.requestMatchers(HttpMethod.GET,
                            "/api/v1/trenes/*/vagones",
                            "/api/v1/incidencias/linea/*",
                            "/api/v1/catalogo/**"
                    ).permitAll();
                    if (swaggerEnabled) {
                        auth.requestMatchers(
                                "/swagger-ui/**",
                                "/swagger-ui.html",
                                "/v3/api-docs/**",
                                "/api/v1/admin/**"
                        ).permitAll();
                    }
                    auth.anyRequest().authenticated();
                });

        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        List<String> origenes = new java.util.ArrayList<>();
        for (String o : (allowedOrigin + "," + origenesExtra).split(",")) {
            String limpio = o.trim().replaceAll("/+$", "");
            if (!limpio.isEmpty() && !origenes.contains(limpio)) origenes.add(limpio);
        }
        config.setAllowedOriginPatterns(origenes);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        config.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}