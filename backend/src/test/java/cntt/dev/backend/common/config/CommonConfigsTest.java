package cntt.dev.backend.common.config;

import cntt.dev.backend.common.clock.IClockProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.auditing.DateTimeProvider;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.StompWebSocketEndpointRegistration;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CommonConfigsTest {

    @Test
    void jacksonConfigWritesIsoDatesAndIgnoresUnknownProperties() {
        JacksonConfig config = new JacksonConfig();
        JsonMapper.Builder builder = JsonMapper.builder();
        config.commonJsonMapperCustomizer().customize(builder);
        JsonMapper mapper = builder.build();

        Instant timestamp = Instant.parse("2026-12-06T12:00:00Z");
        String json = mapper.writeValueAsString(new SamplePayload(timestamp, Duration.ofMinutes(15)));

        assertTrue(json.contains("\"2026-12-06T12:00:00Z\""));
        assertTrue(json.contains("\"PT15M\""));

        SamplePayload parsed = mapper.readValue(
                "{\"createdAt\":\"2026-12-06T12:00:00Z\",\"ttl\":\"PT15M\",\"unknownExtra\":123}",
                SamplePayload.class
        );
        assertEquals(timestamp, parsed.createdAt());
        assertEquals(Duration.ofMinutes(15), parsed.ttl());
    }

    @Test
    @SuppressWarnings("unchecked")
    void jpaAndMongoAuditingDateTimeProvidersUseInjectedClockProvider() {
        Instant fixedInstant = Instant.parse("2026-12-06T14:00:00Z");
        IClockProvider fixedClock = () -> fixedInstant;

        ObjectProvider<IClockProvider> clockProvider = mock(ObjectProvider.class);
        when(clockProvider.getIfAvailable(any())).thenReturn(fixedClock);

        DateTimeProvider jpaProvider = new JpaAuditingConfig().jpaUtcDateTimeProvider(clockProvider);
        DateTimeProvider mongoProvider = new MongoConfig().mongoUtcDateTimeProvider(clockProvider);

        assertEquals(Optional.of(fixedInstant), jpaProvider.getNow());
        assertEquals(Optional.of(fixedInstant), mongoProvider.getNow());
    }

    @Test
    void webSocketStompConfigWiresEndpointBrokerTransportAndInterceptors() {
        ChannelInterceptor interceptor = mock(ChannelInterceptor.class);
        WebSocketStompConfig config = new WebSocketStompConfig(
                List.of(" http://localhost:3000 ", " ", "http://localhost:5173"),
                List.of(interceptor)
        );

        StompEndpointRegistry endpointRegistry = mock(StompEndpointRegistry.class);
        StompWebSocketEndpointRegistration endpointRegistration = mock(StompWebSocketEndpointRegistration.class);
        when(endpointRegistry.addEndpoint("/ws")).thenReturn(endpointRegistration);
        config.registerStompEndpoints(endpointRegistry);
        verify(endpointRegistration).setAllowedOriginPatterns("http://localhost:3000", "http://localhost:5173");

        MessageBrokerRegistry brokerRegistry = mock(MessageBrokerRegistry.class);
        config.configureMessageBroker(brokerRegistry);
        verify(brokerRegistry).enableSimpleBroker("/topic", "/queue");
        verify(brokerRegistry).setApplicationDestinationPrefixes("/app");
        verify(brokerRegistry).setUserDestinationPrefix("/user");

        ChannelRegistration channelRegistration = mock(ChannelRegistration.class);
        config.configureClientInboundChannel(channelRegistration);
        verify(channelRegistration).interceptors(interceptor);

        WebSocketTransportRegistration transportRegistration = mock(WebSocketTransportRegistration.class);
        when(transportRegistration.setMessageSizeLimit(anyInt())).thenReturn(transportRegistration);
        when(transportRegistration.setSendBufferSizeLimit(anyInt())).thenReturn(transportRegistration);
        when(transportRegistration.setSendTimeLimit(anyInt())).thenReturn(transportRegistration);
        config.configureWebSocketTransport(transportRegistration);
        verify(transportRegistration).setMessageSizeLimit(64 * 1024);
        verify(transportRegistration).setSendBufferSizeLimit(512 * 1024);
        verify(transportRegistration).setSendTimeLimit(20_000);
    }

    @Test
    void kafkaAndRedisConfigCreateExpectedBeans() {
        KafkaOperations<?, ?> kafkaOps = mock(KafkaOperations.class);
        CommonErrorHandler errorHandler = new KafkaConfig().kafkaErrorHandler(kafkaOps, Duration.ofSeconds(2), 3);
        assertNotNull(errorHandler);

        RedisConnectionFactory connectionFactory = mock(RedisConnectionFactory.class);
        RedisTemplate<String, Object> template = new RedisConfig().redisTemplate(connectionFactory);
        assertNotNull(template.getKeySerializer());
        assertNotNull(template.getValueSerializer());
        assertNotNull(template.getHashKeySerializer());
        assertNotNull(template.getHashValueSerializer());
    }

    record SamplePayload(Instant createdAt, Duration ttl) {
    }
}
