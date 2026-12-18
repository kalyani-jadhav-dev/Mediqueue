package com.opd;

import com.opd.Models.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.stereotype.Component;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.crypto.SecretKey;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** JWT helper + filter + Spring Security configuration in ONE file. */
public class Security {

    /** Creates / validates JWTs. Logged-out tokens are kept in a revoked list until restart. */
    @Component
    public static class Jwt {
        private final SecretKey key;
        private final long expMs;
        private final Set<String> revoked = ConcurrentHashMap.newKeySet();

        public Jwt(@Value("${jwt.secret}") String secret, @Value("${jwt.expiration-ms}") long expMs) {
            if (secret.getBytes(StandardCharsets.UTF_8).length < 32)
                throw new IllegalStateException("JWT_SECRET must be at least 32 characters");
            this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
            this.expMs = expMs;
        }

        public String create(User u) {
            return Jwts.builder().id(UUID.randomUUID().toString()).subject(u.username)
                    .claim("role", u.role.name())
                    .issuedAt(new Date()).expiration(new Date(System.currentTimeMillis() + expMs))
                    .signWith(key).compact();
        }

        public Claims parse(String token) {
            Claims c = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
            if (revoked.contains(c.getId())) throw new JwtException("Token revoked");
            return c;
        }

        public void revoke(String token) {
            try { revoked.add(parse(token).getId()); } catch (Exception ignored) { }
        }
    }

    /** Reads "Authorization: Bearer xxx" and logs the user in for this request only. */
    public static class JwtFilter extends OncePerRequestFilter {
        private final Jwt jwt;
        public JwtFilter(Jwt jwt) { this.jwt = jwt; }

        @Override
        protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                throws ServletException, IOException {
            String h = req.getHeader("Authorization");
            if (h != null && h.startsWith("Bearer ")) {
                try {
                    Claims c = jwt.parse(h.substring(7));
                    var auth = new UsernamePasswordAuthenticationToken(c.getSubject(), null,
                            List.of(new SimpleGrantedAuthority("ROLE_" + c.get("role", String.class))));
                    SecurityContextHolder.getContext().setAuthentication(auth);
                } catch (Exception e) {
                    // invalid / expired / revoked token -> request stays unauthenticated (401)
                }
            }
            chain.doFilter(req, res);
        }
    }

    @Configuration
    @EnableMethodSecurity
    public static class Config {
        @Bean PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }

        @Bean
        SecurityFilterChain chain(HttpSecurity http, Jwt jwt) throws Exception {
            http.csrf(c -> c.disable())
                .cors(Customizer.withDefaults())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/api/auth/login", "/api/auth/register-patient", "/error").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().denyAll())
                .exceptionHandling(e -> e.authenticationEntryPoint((req, res, ex) -> res.sendError(401, "Unauthorized")))
                .addFilterBefore(new JwtFilter(jwt), UsernamePasswordAuthenticationFilter.class);
            return http.build();
        }

        @Bean
        CorsConfigurationSource corsConfigurationSource(@Value("${cors.origins}") String origins) {
            CorsConfiguration c = new CorsConfiguration();
            c.setAllowedOrigins(List.of(origins.split(",")));
            c.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
            c.setAllowedHeaders(List.of("*"));
            UrlBasedCorsConfigurationSource s = new UrlBasedCorsConfigurationSource();
            s.registerCorsConfiguration("/api/**", c);
            return s;
        }
    }
}
