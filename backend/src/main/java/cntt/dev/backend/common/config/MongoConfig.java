package cntt.dev.backend.common.config;

import cntt.dev.backend.common.clock.IClockProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.auditing.DateTimeProvider;
import org.springframework.data.mongodb.config.EnableMongoAuditing;

import java.time.Instant;
import java.util.Optional;

@Configuration
@ConditionalOnProperty(name = "app.auditing.mongo.enabled", havingValue = "true", matchIfMissing = true)
@EnableMongoAuditing(dateTimeProviderRef = "mongoUtcDateTimeProvider")
public class MongoConfig {

    @Bean("mongoUtcDateTimeProvider")
    public DateTimeProvider mongoUtcDateTimeProvider(ObjectProvider<IClockProvider> clockProvider) {
        return () -> Optional.of(clockProvider.getIfAvailable(() -> Instant::now).now());
    }
}
