package cntt.dev.backend.common.event;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public abstract class BaseDomainEvent implements IDomainEvent {
    private final String eventId;
    private final Instant occurredAt;

    protected BaseDomainEvent() {
        this(UUID.randomUUID().toString(), Instant.now());
    }

    protected BaseDomainEvent(Instant occurredAt) {
        this(UUID.randomUUID().toString(), occurredAt);
    }

    protected BaseDomainEvent(String eventId, Instant occurredAt) {
        if (eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException("eventId must not be null or blank");
        }
        this.eventId = eventId.trim();
        this.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    }

    @Override
    public String eventId() {
        return this.eventId;
    }

    @Override
    public Instant occurredAt() {
        return this.occurredAt;
    }
}
