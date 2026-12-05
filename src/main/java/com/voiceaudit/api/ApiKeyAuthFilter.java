package com.voiceaudit.api;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Requires a shared API key ({@code X-API-Key} header) on every {@code /api/**} request,
 * since those endpoints expose call transcripts and accept writes. The static dashboard,
 * Swagger docs and {@code /actuator/health} stay public; the dashboard asks the operator
 * for the key and sends it on its own API calls.
 *
 * <p>Auth is on by default and the app refuses to start with auth on and no key set,
 * so a missing environment variable can never silently expose the API.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ApiKeyAuthFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-API-Key";

    private final boolean enabled;
    private final byte[] expectedKey;

    public ApiKeyAuthFilter(
            @Value("${audit.auth.enabled:true}") boolean enabled,
            @Value("${audit.auth.api-key:}") String apiKey) {
        this.enabled = enabled;
        if (enabled && (apiKey == null || apiKey.isBlank())) {
            throw new IllegalStateException(
                    "audit.auth.enabled=true but no API key is set: set AUDIT_API_KEY, "
                            + "or set AUDIT_AUTH_ENABLED=false for local experiments only");
        }
        this.expectedKey = apiKey == null ? new byte[0] : apiKey.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !enabled || !path.startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String provided = request.getHeader(HEADER);
        // Constant-time comparison so the key cannot be guessed byte by byte from response timing.
        if (provided != null
                && MessageDigest.isEqual(expectedKey, provided.getBytes(StandardCharsets.UTF_8))) {
            chain.doFilter(request, response);
            return;
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"error\":\"Missing or invalid " + HEADER + " header\"}");
    }
}
