package cntt.dev.backend.common.event;

import cntt.dev.backend.common.clock.IClockProvider;
import cntt.dev.backend.common.web.CorrelationTraceFilter;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.support.SendResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OutboxRelaySchedulerTest {

    private static final Instant NOW = Instant.parse("2026-12-06T12:00:00Z");

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final IClockProvider clockProvider = () -> NOW;

    @Test
    @SuppressWarnings("unchecked")
    void relayPendingEventsSkipsKafkaWhenBatchIsEmpty() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        KafkaOperations<Object, Object> kafkaOps = mock(KafkaOperations.class);
        when(repository.claimPendingBatch(50)).thenReturn(List.of());

        OutboxRelayScheduler scheduler = createScheduler(repository, kafkaOps, 3);
        scheduler.relayPendingEvents();

        verify(kafkaOps, never()).send(any(ProducerRecord.class));
        verify(repository, never()).saveAll(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void relayPendingEventsPublishesJsonNodeWithHeadersAndMarksPublished() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        KafkaOperations<Object, Object> kafkaOps = mock(KafkaOperations.class);

        String eventId = UUID.randomUUID().toString();
        OutboxEventEntity entity = OutboxEventEntity.pending(
                new TestDomainEvent(eventId, NOW.minusSeconds(10), "USER", "user-42", "instagram.user.registered"),
                "{\"eventId\":\"" + eventId + "\",\"traceId\":\"trace-99\",\"username\":\"huy\"}",
                NOW
        );

        when(repository.claimPendingBatch(50)).thenReturn(List.of(entity));
        when(kafkaOps.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));

        OutboxRelayScheduler scheduler = createScheduler(repository, kafkaOps, 3);
        scheduler.relayPendingEvents();

        ArgumentCaptor<ProducerRecord<Object, Object>> recordCaptor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaOps).send(recordCaptor.capture());

        ProducerRecord<Object, Object> sent = recordCaptor.getValue();
        assertEquals("instagram.user.registered", sent.topic());
        assertEquals("user-42", sent.key());
        assertTrue(sent.value() instanceof JsonNode);
        assertEquals("huy", ((JsonNode) sent.value()).get("username").asString());
        assertEquals(eventId, headerValue(sent, "X-Event-Id"));
        assertEquals("TestDomainEvent", headerValue(sent, "X-Event-Type"));
        assertEquals("USER", headerValue(sent, "X-Aggregate-Type"));
        assertEquals("trace-99", headerValue(sent, CorrelationTraceFilter.TRACE_ID_HEADER));

        assertEquals(OutboxStatus.PUBLISHED, entity.getStatus());
        assertEquals(NOW, entity.getPublishedAt());
        assertNull(entity.getNextRetryAt());
        verify(repository).saveAll(List.of(entity));
    }

    @Test
    @SuppressWarnings("unchecked")
    void relayPendingEventsSchedulesExponentialBackoffAndEventuallyMarksFailed() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        KafkaOperations<Object, Object> kafkaOps = mock(KafkaOperations.class);

        OutboxEventEntity failingEvent = OutboxEventEntity.pending(
                new TestDomainEvent(UUID.randomUUID().toString(), NOW, "POST", "post-1", "instagram.post.published"),
                "{\"postId\":\"post-1\"}",
                NOW
        );
        OutboxEventEntity healthyEvent = OutboxEventEntity.pending(
                new TestDomainEvent(UUID.randomUUID().toString(), NOW, "POST", "post-2", "instagram.post.published"),
                "{\"postId\":\"post-2\"}",
                NOW
        );

        CompletableFuture<SendResult<Object, Object>> failedFuture = new CompletableFuture<>();
        failedFuture.completeExceptionally(new RuntimeException("Kafka broker down"));

        when(repository.claimPendingBatch(50)).thenReturn(List.of(failingEvent, healthyEvent));
        when(kafkaOps.send(any(ProducerRecord.class)))
                .thenReturn(failedFuture)
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));

        OutboxRelayScheduler scheduler = createScheduler(repository, kafkaOps, 2);
        scheduler.relayPendingEvents();

        // First failure: retry 1 of 2 -> still PENDING with initial 5s backoff, while second event succeeds
        assertEquals(OutboxStatus.PENDING, failingEvent.getStatus());
        assertEquals(1, failingEvent.getRetryCount());
        assertEquals(NOW.plusSeconds(5), failingEvent.getNextRetryAt());
        assertEquals(OutboxStatus.PUBLISHED, healthyEvent.getStatus());

        // Second failure: retry 2 of 2 -> permanently FAILED
        when(repository.claimPendingBatch(50)).thenReturn(List.of(failingEvent));
        when(kafkaOps.send(any(ProducerRecord.class))).thenReturn(failedFuture);

        scheduler.relayPendingEvents();
        assertEquals(OutboxStatus.FAILED, failingEvent.getStatus());
        assertEquals(2, failingEvent.getRetryCount());
        assertNull(failingEvent.getNextRetryAt());
    }

    @Test
    @SuppressWarnings("unchecked")
    void purgePublishedEventsDeletesRecordsOlderThanRetention() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        KafkaOperations<Object, Object> kafkaOps = mock(KafkaOperations.class);
        when(repository.deletePublishedBefore(NOW.minus(Duration.ofDays(7)))).thenReturn(12);

        OutboxRelayScheduler scheduler = createScheduler(repository, kafkaOps, 3);
        int deleted = scheduler.purgePublishedEvents();

        assertEquals(12, deleted);
        verify(repository).deletePublishedBefore(NOW.minus(Duration.ofDays(7)));
    }

    @Test
    void baseDomainEventGeneratesValidUuidStringId() {
        TestDomainEvent event = new TestDomainEvent(NOW, "USER", "u-1", "instagram.user.registered");
        assertNotNull(UUID.fromString(event.eventId()));
        assertEquals(NOW, event.occurredAt());
    }

    private OutboxRelayScheduler createScheduler(
            OutboxEventRepository repository,
            KafkaOperations<Object, Object> kafkaOps,
            int maxRetries
    ) {
        return new OutboxRelayScheduler(
                repository,
                kafkaOps,
                objectMapper,
                clockProvider,
                50,
                maxRetries,
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                Duration.ofDays(7)
        );
    }

    private static String headerValue(ProducerRecord<Object, Object> record, String key) {
        var header = record.headers().lastHeader(key);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }

    static final class TestDomainEvent extends BaseDomainEvent {
        private final String aggregateType;
        private final String aggregateId;
        private final String topic;

        TestDomainEvent(Instant occurredAt, String aggregateType, String aggregateId, String topic) {
            super(occurredAt);
            this.aggregateType = aggregateType;
            this.aggregateId = aggregateId;
            this.topic = topic;
        }

        TestDomainEvent(String eventId, Instant occurredAt, String aggregateType, String aggregateId, String topic) {
            super(eventId, occurredAt);
            this.aggregateType = aggregateType;
            this.aggregateId = aggregateId;
            this.topic = topic;
        }

        @Override
        public String aggregateType() {
            return aggregateType;
        }

        @Override
        public String aggregateId() {
            return aggregateId;
        }

        @Override
        public String topic() {
            return topic;
        }
    }
}
