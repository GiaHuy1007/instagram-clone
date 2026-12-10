package cntt.dev.backend.common.clock;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;

@Component
public class SystemUtcClockProvider implements IClockProvider {
    private final Clock utcClock;

    public SystemUtcClockProvider() {
        this.utcClock = Clock.systemUTC();
    }

    @Override
    public Instant now() {
        return utcClock.instant();
    }
}
