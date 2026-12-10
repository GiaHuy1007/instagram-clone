package cntt.dev.backend.common.clock;

import java.time.Instant;

public interface IClockProvider {
    Instant now();
}
