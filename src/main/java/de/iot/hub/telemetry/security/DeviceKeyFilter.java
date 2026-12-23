package de.iot.hub.telemetry.security;

import de.iot.hub.telemetry.service.DeviceKeyService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Turns a valid X-API-Key header into an authenticated {@link Device}. It never rejects a request itself:
 * without a valid key the request stays anonymous, and the authorization rules answer 401.
 * Deliberately not a Spring bean, because Spring Boot would also run it outside the security chain.
 */
@RequiredArgsConstructor
class DeviceKeyFilter extends OncePerRequestFilter {
    static final String HEADER = "X-API-Key";

    private final DeviceKeyService keys;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String key = request.getHeader(HEADER);
        if (key != null) {
            keys.authenticate(key).ifPresent(device -> {
                SecurityContext context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(new PreAuthenticatedAuthenticationToken(
                        device, null, AuthorityUtils.createAuthorityList("ROLE_" + Device.ROLE)));
                SecurityContextHolder.setContext(context);
            });
        }
        chain.doFilter(request, response);
    }
}
