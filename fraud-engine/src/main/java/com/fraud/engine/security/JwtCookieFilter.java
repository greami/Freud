package com.fraud.engine.security;

import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Set;

/**
 * Autenticazione tramite JWT nel cookie HttpOnly. Difesa CSRF: cookie SameSite=Strict piu' header obbligatorio
 * {@code X-Requested-With: fraud-ui} sulle richieste che modificano stato (non impostabile da un form cross-site).
 */
@Component
public class JwtCookieFilter extends OncePerRequestFilter {

    private static final Set<String> SAFE = Set.of(HttpMethod.GET.name(), HttpMethod.HEAD.name(), HttpMethod.OPTIONS.name());

    private final JwtService jwt;

    public JwtCookieFilter(JwtService jwt) {
        this.jwt = jwt;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        if (!SAFE.contains(req.getMethod()) && !"fraud-ui".equals(req.getHeader("X-Requested-With"))) {
            res.sendError(HttpServletResponse.SC_FORBIDDEN, "Header X-Requested-With mancante");
            return;
        }
        if (req.getCookies() != null) {
            for (Cookie c : req.getCookies()) {
                if (JwtService.COOKIE.equals(c.getName())) {
                    try {
                        Claims claims = jwt.parse(c.getValue());
                        var auth = new UsernamePasswordAuthenticationToken(claims.getSubject(), null,
                                List.of(new SimpleGrantedAuthority("ROLE_" + claims.get("role", String.class))));
                        SecurityContextHolder.getContext().setAuthentication(auth);
                    } catch (Exception ignored) {
                        // token scaduto o manomesso: la richiesta resta anonima e verra' respinta con 401
                    }
                }
            }
        }
        chain.doFilter(req, res);
    }
}
