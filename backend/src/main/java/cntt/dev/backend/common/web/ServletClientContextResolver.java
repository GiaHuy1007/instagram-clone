package cntt.dev.backend.common.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

import java.util.Locale;

@Component
public class ServletClientContextResolver implements IClientContextResolver {
    private static final int MAX_USER_AGENT_LENGTH = 512;
    private static final String IPV4_MAPPED_IPV6_PREFIX = "::ffff:";

    @Override
    public ClientContext resolve(HttpServletRequest request) {
        if (request == null) {
            return new ClientContext(ClientContext.UNKNOWN, ClientContext.UNKNOWN);
        }

        // Relies on Tomcat RemoteIpValve (server.tomcat.remoteip.*) to prevent X-Forwarded-For spoofing
        String ipAddress = normalizeIp(request.getRemoteAddr());
        String userAgent = sanitizeUserAgent(request.getHeader(HttpHeaders.USER_AGENT));
        return new ClientContext(ipAddress, userAgent);
    }

    private static String normalizeIp(String rawIp) {
        if (rawIp == null || rawIp.isBlank()) {
            return ClientContext.UNKNOWN;
        }

        String normalized = rawIp.trim();
        if ("0:0:0:0:0:0:0:1".equals(normalized) || "0:0:0:0:0:0:0:0:1".equals(normalized)) {
            return "::1";
        }
        if (normalized.toLowerCase(Locale.ROOT).startsWith(IPV4_MAPPED_IPV6_PREFIX)) {
            String ipv4 = normalized.substring(IPV4_MAPPED_IPV6_PREFIX.length());
            if (!ipv4.isBlank()) {
                return ipv4;
            }
        }
        return normalized;
    }

    private static String sanitizeUserAgent(String rawUserAgent) {
        if (rawUserAgent == null || rawUserAgent.isBlank()) {
            return ClientContext.UNKNOWN;
        }

        String sanitized = rawUserAgent.replaceAll("[\\p{Cntrl}]+", " ").trim();
        if (sanitized.isEmpty()) {
            return ClientContext.UNKNOWN;
        }
        return sanitized.length() > MAX_USER_AGENT_LENGTH
                ? sanitized.substring(0, MAX_USER_AGENT_LENGTH)
                : sanitized;
    }
}
