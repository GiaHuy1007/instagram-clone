package cntt.dev.backend.common.web;

public record ClientContext(
        String ipAddress,
        String userAgent
) {
    public static final String UNKNOWN = "unknown";

    public ClientContext {
        ipAddress = (ipAddress == null || ipAddress.isBlank()) ? UNKNOWN : ipAddress.trim();
        userAgent = (userAgent == null || userAgent.isBlank()) ? UNKNOWN : userAgent.trim();
    }
}
