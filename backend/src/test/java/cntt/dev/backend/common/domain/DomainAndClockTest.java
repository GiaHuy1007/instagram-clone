package cntt.dev.backend.common.domain;

import cntt.dev.backend.common.clock.SystemUtcClockProvider;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DomainAndClockTest {

    @Test
    void systemUtcClockProviderReturnsCurrentInstant() {
        SystemUtcClockProvider provider = new SystemUtcClockProvider();
        Instant before = Instant.now();
        Instant actual = provider.now();
        Instant after = Instant.now();

        assertNotNull(actual);
        assertFalse(actual.isBefore(before));
        assertFalse(actual.isAfter(after));
    }

    @Test
    void baseEntityEqualityReliesOnNonNullIdAndConcreteType() {
        String sameId = UUID.randomUUID().toString();
        Instant now = Instant.parse("2026-12-06T12:00:00Z");

        SampleSoftDeletable first = new SampleSoftDeletable(sameId, now, now, 1L, null);
        SampleSoftDeletable second = new SampleSoftDeletable(sameId, now, now, 2L, null);
        SampleSoftDeletable different = new SampleSoftDeletable(UUID.randomUUID().toString(), now, now, 1L, null);
        SampleSoftDeletable transientOne = new SampleSoftDeletable(null, now, now, 0L, null);
        SampleSoftDeletable transientTwo = new SampleSoftDeletable(null, now, now, 0L, null);
        OtherEntity otherType = new OtherEntity(sameId, now);

        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        assertNotEquals(first, different);
        assertNotEquals(transientOne, transientTwo);
        assertNotEquals(first, otherType);
    }

    @Test
    void softDeletableEntityMarksDeletedIdempotentlyAndRestores() {
        Instant createdAt = Instant.parse("2026-12-06T12:00:00Z");
        Instant deletedAt = Instant.parse("2026-12-06T13:00:00Z");
        Instant later = Instant.parse("2026-12-06T14:00:00Z");

        SampleSoftDeletable entity = new SampleSoftDeletable(UUID.randomUUID().toString(), createdAt, createdAt, 3L, null);

        assertEquals(3L, entity.getVersion());
        assertEquals(createdAt, entity.getUpdatedAt());
        assertFalse(entity.isDeleted());
        assertNull(entity.getDeletedAt());

        assertThrows(NullPointerException.class, () -> entity.markDeleted(null));

        entity.markDeleted(deletedAt);
        assertTrue(entity.isDeleted());
        assertEquals(deletedAt, entity.getDeletedAt());

        entity.markDeleted(later);
        assertEquals(deletedAt, entity.getDeletedAt());

        entity.restore();
        assertFalse(entity.isDeleted());
        assertNull(entity.getDeletedAt());
    }

    static final class SampleSoftDeletable extends SoftDeletableEntity {
        SampleSoftDeletable(String id, Instant createdAt, Instant updatedAt, long version, Instant deletedAt) {
            super(id, createdAt, updatedAt, version, deletedAt);
        }
    }

    static final class OtherEntity extends BaseEntity {
        OtherEntity(String id, Instant createdAt) {
            super(id, createdAt);
        }
    }
}
