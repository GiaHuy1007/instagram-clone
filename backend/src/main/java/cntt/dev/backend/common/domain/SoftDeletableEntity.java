package cntt.dev.backend.common.domain;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;

@Getter
@MappedSuperclass
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public abstract class SoftDeletableEntity extends AuditableEntity {

    @Column(name = "deleted_at")
    protected Instant deletedAt;

    protected SoftDeletableEntity(String id, Instant createdAt, Instant updatedAt, long version, Instant deletedAt) {
        super(id, createdAt, updatedAt, version);
        this.deletedAt = deletedAt;
    }

    public boolean isDeleted() {
        return deletedAt != null;
    }

    public void markDeleted(Instant when) {
        Objects.requireNonNull(when, "when must not be null");
        if (this.deletedAt == null) {
            this.deletedAt = when;
        }
    }

    public void restore() {
        this.deletedAt = null;
    }
}
