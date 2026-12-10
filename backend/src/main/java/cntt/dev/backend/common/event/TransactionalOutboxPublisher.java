package cntt.dev.backend.common.event;

import cntt.dev.backend.common.clock.IClockProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.util.Objects;

@Component
public class TransactionalOutboxPublisher implements IDomainEventPublisher {
    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final IClockProvider clockProvider;

    public TransactionalOutboxPublisher(
            OutboxEventRepository outboxEventRepository,
            ObjectMapper objectMapper,
            IClockProvider clockProvider
    ) {
        this.outboxEventRepository = Objects.requireNonNull(
                outboxEventRepository,
                "outboxEventRepository must not be null"
        );
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.clockProvider = Objects.requireNonNull(clockProvider, "clockProvider must not be null");
    }

    @Override
    // Enforces atomic outbox write inside the caller's DB transaction to prevent dual-write inconsistency
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(IDomainEvent event) {
        Objects.requireNonNull(event, "event must not be null");

        String serializedPayload = serializePayload(event);
        OutboxEventEntity outboxEvent = OutboxEventEntity.pending(event, serializedPayload, clockProvider.now());
        outboxEventRepository.save(outboxEvent);
    }

    private String serializePayload(IDomainEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JacksonException ex) {
            throw new IllegalStateException(
                    "Failed to serialize domain event [" + event.eventType() + ", id=" + event.eventId() + "]",
                    ex
            );
        }
    }
}
