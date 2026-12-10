package cntt.dev.backend.common.event;

public interface IDomainEventPublisher {
    void publish(IDomainEvent event);
}
