package cntt.dev.backend.common.event;

import cntt.dev.backend.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.Objects;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(
        name = "outbox_events",
        indexes = {
                @Index(name = "idx_outbox_events_relay", columnList = "status, next_retry_at, created_at")
        }
)
public class OutboxEventEntity extends BaseEntity implements Persistable<String> {
    @Column(name = "aggregate_type", length = 60, nullable = false, updatable = false)
    private String aggregateType;

    @Column(name = "aggregate_id", length = 64, nullable = false, updatable = false)
    private String aggregateId;

    @Column(name = "event_type", length = 100, nullable = false, updatable = false)
    private String eventType;

    @Column(name = "topic", length = 120, nullable = false, updatable = false)
    private String topic;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", columnDefinition = "jsonb", nullable = false, updatable = false)
    private String payload;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 20, nullable = false)
    private OutboxStatus status;

    @Column(name = "retry_count", nullable = false)
    private int retryCount;

    @Column(name = "next_retry_at")
    private Instant nextRetryAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Transient
    private boolean isNew = true;

    private OutboxEventEntity(
            String id,
            String aggregateType,
            String aggregateId,
            String eventType,
            String topic,
            String payload,
            Instant createdAt
    ) {
        super(id, createdAt);
        this.aggregateType = aggregateType;
        this.aggregateId = aggregateId;
        this.eventType = eventType;
        this.topic = topic;
        this.payload = payload;
        this.status = OutboxStatus.PENDING;
        this.retryCount = 0;
    }

    public static OutboxEventEntity pending(IDomainEvent event, String serializedPayload, Instant fallbackCreatedAt) {
        Objects.requireNonNull(event, "event must not be null");
        String eventId = requireNotBlank(event.eventId(), "eventId");
        String aggregateType = requireNotBlank(event.aggregateType(), "aggregateType");
        String aggregateId = requireNotBlank(event.aggregateId(), "aggregateId");
        String eventType = requireNotBlank(event.eventType(), "eventType");
        String topic = requireNotBlank(event.topic(), "topic");
        String payload = requireNotBlank(serializedPayload, "payload");
        Instant occurredAt = event.occurredAt() != null
                ? event.occurredAt()
                : Objects.requireNonNull(fallbackCreatedAt, "fallbackCreatedAt must not be null");

        return new OutboxEventEntity(
                eventId,
                aggregateType,
                aggregateId,
                eventType,
                topic,
                payload,
                occurredAt
        );
    }

    public void markPublished(Instant publishedAt) {
        this.status = OutboxStatus.PUBLISHED;
        this.publishedAt = Objects.requireNonNull(publishedAt, "publishedAt must not be null");
        this.nextRetryAt = null;
    }

    public void markRetryOrFailed(Instant nextRetryAt, int maxRetries) {
        if (maxRetries < 1) {
            throw new IllegalArgumentException("maxRetries must be at least 1");
        }
        this.retryCount++;
        if (this.retryCount >= maxRetries) {
            this.status = OutboxStatus.FAILED;
            this.nextRetryAt = null;
        } else {
            this.status = OutboxStatus.PENDING;
            this.nextRetryAt = Objects.requireNonNull(nextRetryAt, "nextRetryAt must not be null");
        }
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    @PostPersist
    @PostLoad
    void markNotNew() {
        this.isNew = false;
    }

    private static String requireNotBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be null or blank");
        }
        return value.trim();
    }
}
