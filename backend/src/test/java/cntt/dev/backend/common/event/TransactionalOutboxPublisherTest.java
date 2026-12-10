package cntt.dev.backend.common.event;

import cntt.dev.backend.common.clock.IClockProvider;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransactionalOutboxPublisherTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-06T11:00:00Z");

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final IClockProvider clockProvider = () -> FIXED_NOW;

    @Test
    void publishSerializesEventAndSavesPendingOutboxRecord() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        TransactionalOutboxPublisher publisher = new TransactionalOutboxPublisher(repository, objectMapper, clockProvider);

        String eventId = UUID.randomUUID().toString();
        Instant occurredAt = Instant.parse("2026-12-06T10:30:00Z");
        SampleUserRegisteredEvent event = new SampleUserRegisteredEvent(
                eventId,
                "USER",
                "user-123",
                "instagram.user.registered",
                occurredAt,
                "giahuy"
        );

        publisher.publish(event);

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(repository).save(captor.capture());

        OutboxEventEntity saved = captor.getValue();
        assertEquals(eventId, saved.getId());
        assertEquals("USER", saved.getAggregateType());
        assertEquals("user-123", saved.getAggregateId());
        assertEquals("SampleUserRegisteredEvent", saved.getEventType());
        assertEquals("instagram.user.registered", saved.getTopic());
        assertEquals(OutboxStatus.PENDING, saved.getStatus());
        assertEquals(0, saved.getRetryCount());
        assertEquals(occurredAt, saved.getCreatedAt());
        assertNull(saved.getPublishedAt());
        assertTrue(saved.isNew());

        JsonNode payload = objectMapper.readTree(saved.getPayload());
        assertEquals(eventId, payload.get("eventId").asString());
        assertEquals("giahuy", payload.get("username").asString());
    }

    @Test
    void publishFallsBackToClockProviderWhenEventOccurredAtIsNull() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        TransactionalOutboxPublisher publisher = new TransactionalOutboxPublisher(repository, objectMapper, clockProvider);

        SampleUserRegisteredEvent event = new SampleUserRegisteredEvent(
                UUID.randomUUID().toString(),
                "USER",
                "user-123",
                "instagram.user.registered",
                null,
                "giahuy"
        );

        publisher.publish(event);

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(repository).save(captor.capture());
        assertEquals(FIXED_NOW, captor.getValue().getCreatedAt());
    }

    @Test
    void publishRejectsNullEventWithoutSaving() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        TransactionalOutboxPublisher publisher = new TransactionalOutboxPublisher(repository, objectMapper, clockProvider);

        assertThrows(NullPointerException.class, () -> publisher.publish(null));
        verify(repository, never()).save(any());
    }

    @Test
    void publishRejectsBlankTopicWithoutSaving() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        TransactionalOutboxPublisher publisher = new TransactionalOutboxPublisher(repository, objectMapper, clockProvider);

        SampleUserRegisteredEvent invalidEvent = new SampleUserRegisteredEvent(
                UUID.randomUUID().toString(),
                "USER",
                "user-123",
                "   ",
                FIXED_NOW,
                "giahuy"
        );

        assertThrows(IllegalArgumentException.class, () -> publisher.publish(invalidEvent));
        verify(repository, never()).save(any());
    }

    @Test
    void publishWrapsJacksonFailureAndDoesNotSave() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        ObjectMapper failingMapper = mock(ObjectMapper.class);
        JacksonException cause = mock(JacksonException.class);
        when(failingMapper.writeValueAsString(any())).thenThrow(cause);

        TransactionalOutboxPublisher publisher = new TransactionalOutboxPublisher(repository, failingMapper, clockProvider);
        SampleUserRegisteredEvent event = new SampleUserRegisteredEvent(
                UUID.randomUUID().toString(),
                "USER",
                "user-123",
                "instagram.user.registered",
                FIXED_NOW,
                "giahuy"
        );

        IllegalStateException thrown = assertThrows(IllegalStateException.class, () -> publisher.publish(event));
        assertSame(cause, thrown.getCause());
        verify(repository, never()).save(any());
    }

    @Test
    void publishRequiresMandatoryActiveTransaction() throws NoSuchMethodException {
        Method publishMethod = TransactionalOutboxPublisher.class.getMethod("publish", IDomainEvent.class);
        Transactional transactional = publishMethod.getAnnotation(Transactional.class);

        assertNotNull(transactional);
        assertEquals(Propagation.MANDATORY, transactional.propagation());
    }

    record SampleUserRegisteredEvent(
            String eventId,
            String aggregateType,
            String aggregateId,
            String topic,
            Instant occurredAt,
            String username
    ) implements IDomainEvent {
    }
}
