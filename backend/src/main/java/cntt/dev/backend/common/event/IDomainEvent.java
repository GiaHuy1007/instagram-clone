package cntt.dev.backend.common.event;

import java.time.Instant;

public interface IDomainEvent {
    String eventId();

    String aggregateType();

    String aggregateId();

    String topic();

    Instant occurredAt();

    default String eventType() {
        return getClass().getSimpleName();
    }
}
