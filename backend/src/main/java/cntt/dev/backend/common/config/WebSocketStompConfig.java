package cntt.dev.backend.common.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;

import java.util.List;

@Configuration
@EnableWebSocketMessageBroker
public class WebSocketStompConfig implements WebSocketMessageBrokerConfigurer {
    private static final int MAX_MESSAGE_SIZE_BYTES = 64 * 1024;
    private static final int SEND_BUFFER_SIZE_BYTES = 512 * 1024;
    private static final int SEND_TIME_LIMIT_MS = 20_000;

    private final List<String> allowedOrigins;
    private final List<ChannelInterceptor> inboundInterceptors;

    public WebSocketStompConfig(
            @Value("${app.cors.allowed-origins:http://localhost:3000,http://localhost:5173}") List<String> allowedOrigins,
            List<ChannelInterceptor> inboundInterceptors
    ) {
        this.allowedOrigins = allowedOrigins == null ? List.of() : List.copyOf(allowedOrigins);
        this.inboundInterceptors = inboundInterceptors == null ? List.of() : List.copyOf(inboundInterceptors);
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        String[] origins = allowedOrigins.stream()
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toArray(String[]::new);

        registry.addEndpoint("/ws")
                .setAllowedOriginPatterns(origins);
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        // Simple in-memory broker for local/V1; multi-node fan-out uses Redis Pub/Sub in chat module
        registry.enableSimpleBroker("/topic", "/queue");
        registry.setApplicationDestinationPrefixes("/app");
        registry.setUserDestinationPrefix("/user");
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        if (!inboundInterceptors.isEmpty()) {
            registration.interceptors(inboundInterceptors.toArray(ChannelInterceptor[]::new));
        }
    }

    @Override
    public void configureWebSocketTransport(WebSocketTransportRegistration registration) {
        registration.setMessageSizeLimit(MAX_MESSAGE_SIZE_BYTES)
                .setSendBufferSizeLimit(SEND_BUFFER_SIZE_BYTES)
                .setSendTimeLimit(SEND_TIME_LIMIT_MS);
    }
}
