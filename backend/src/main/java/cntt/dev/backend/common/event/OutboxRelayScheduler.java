package cntt.dev.backend.common.event;

import cntt.dev.backend.common.clock.IClockProvider;
import cntt.dev.backend.common.web.CorrelationTraceFilter;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
@EnableScheduling
@ConditionalOnBean({OutboxEventRepository.class, KafkaOperations.class})
@ConditionalOnProperty(name = "app.outbox.relay.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelayScheduler {
    private static final String HEADER_EVENT_ID = "X-Event-Id";
    private static final String HEADER_EVENT_TYPE = "X-Event-Type";
    private static final String HEADER_AGGREGATE_TYPE = "X-Aggregate-Type";
    private static final Duration MAX_BACKOFF = Duration.ofMinutes(30);

    private final OutboxEventRepository outboxRepository;
    private final KafkaOperations<Object, Object> kafkaOperations;
    private final ObjectMapper objectMapper;
    private final IClockProvider clockProvider;
    private final int batchSize;
    private final int maxRetries;
    private final Duration initialRetryDelay;
    private final Duration sendTimeout;
    private final Duration retention;

    public OutboxRelayScheduler(
            OutboxEventRepository outboxRepository,
            KafkaOperations<Object, Object> kafkaOperations,
            ObjectMapper objectMapper,
            IClockProvider clockProvider,
            @Value("${app.outbox.relay.batch-size:50}") int batchSize,
            @Value("${app.outbox.relay.max-retries:5}") int maxRetries,
            @Value("${app.outbox.relay.initial-retry-delay:5s}") Duration initialRetryDelay,
            @Value("${app.outbox.relay.send-timeout:5s}") Duration sendTimeout,
            @Value("${app.outbox.relay.retention:7d}") Duration retention
    ) {
        this.outboxRepository = Objects.requireNonNull(outboxRepository, "outboxRepository must not be null");
        this.kafkaOperations = Objects.requireNonNull(kafkaOperations, "kafkaOperations must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.clockProvider = Objects.requireNonNull(clockProvider, "clockProvider must not be null");
        this.batchSize = Math.max(1, batchSize);
        this.maxRetries = Math.max(1, maxRetries);
        this.initialRetryDelay = initialRetryDelay == null || initialRetryDelay.isNegative()
                ? Duration.ofSeconds(5)
                : initialRetryDelay;
        this.sendTimeout = sendTimeout == null || sendTimeout.isNegative() || sendTimeout.isZero()
                ? Duration.ofSeconds(5)
                : sendTimeout;
        this.retention = retention == null || retention.isNegative() || retention.isZero()
                ? Duration.ofDays(7)
                : retention;
    }

    @Scheduled(fixedDelayString = "${app.outbox.relay.fixed-delay-ms:1000}")
    @Transactional
    public void relayPendingEvents() {
        List<OutboxEventEntity> batch = outboxRepository.claimPendingBatch(batchSize);
        if (batch.isEmpty()) {
            return;
        }

        for (OutboxEventEntity event : batch) {
            relaySingleEvent(event);
        }
        outboxRepository.saveAll(batch);
    }

    @Scheduled(cron = "${app.outbox.relay.cleanup-cron:0 0 3 * * *}")
    @Transactional
    public int purgePublishedEvents() {
        Instant cutoff = clockProvider.now().minus(retention);
        int deleted = outboxRepository.deletePublishedBefore(cutoff);
        if (deleted > 0) {
            log.info("Purged {} published outbox event(s) older than {}", deleted, cutoff);
        }
        return deleted;
    }

    private void relaySingleEvent(OutboxEventEntity event) {
        try {
            JsonNode payloadNode = objectMapper.readTree(event.getPayload());
            ProducerRecord<Object, Object> record = new ProducerRecord<>(
                    event.getTopic(),
                    event.getAggregateId(),
                    payloadNode
            );
            addHeader(record, HEADER_EVENT_ID, event.getId());
            addHeader(record, HEADER_EVENT_TYPE, event.getEventType());
            addHeader(record, HEADER_AGGREGATE_TYPE, event.getAggregateType());

            String traceId = extractTraceId(payloadNode);
            if (traceId != null) {
                addHeader(record, CorrelationTraceFilter.TRACE_ID_HEADER, traceId);
            }

            kafkaOperations.send(record).get(sendTimeout.toMillis(), TimeUnit.MILLISECONDS);
            event.markPublished(clockProvider.now());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            scheduleRetryOrFail(event, ex);
        } catch (Exception ex) {
            scheduleRetryOrFail(event, ex);
        }
    }

    private void scheduleRetryOrFail(OutboxEventEntity event, Exception ex) {
        Instant now = clockProvider.now();
        Instant nextRetryAt = now.plus(calculateBackoff(event.getRetryCount()));
        event.markRetryOrFailed(nextRetryAt, maxRetries);

        if (event.getStatus() == OutboxStatus.FAILED) {
            log.error(
                    "Outbox event [id={}, topic={}, type={}] permanently FAILED after {} attempts",
                    event.getId(),
                    event.getTopic(),
                    event.getEventType(),
                    event.getRetryCount(),
                    ex
            );
        } else {
            log.warn(
                    "Outbox event [id={}, topic={}, type={}] relay failed (attempt {}/{}), next retry at {}: {}",
                    event.getId(),
                    event.getTopic(),
                    event.getEventType(),
                    event.getRetryCount(),
                    maxRetries,
                    event.getNextRetryAt(),
                    ex.getMessage()
            );
        }
    }

    private Duration calculateBackoff(int currentRetryCount) {
        int exponent = Math.min(Math.max(0, currentRetryCount), 10);
        long multiplier = 1L << exponent;
        Duration candidate = initialRetryDelay.multipliedBy(multiplier);
        return candidate.compareTo(MAX_BACKOFF) > 0 ? MAX_BACKOFF : candidate;
    }

    private static void addHeader(ProducerRecord<Object, Object> record, String key, String value) {
        if (value != null && !value.isBlank()) {
            record.headers().add(key, value.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String extractTraceId(JsonNode payloadNode) {
        if (payloadNode != null && payloadNode.hasNonNull("traceId")) {
            String value = payloadNode.get("traceId").asString();
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return CorrelationTraceFilter.currentTraceIdOrNull();
    }
}
