package cntt.dev.backend.user.internal.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.Objects;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "user_profiles")
public class UserProfile {

    @Id
    @Column(name = "user_id", length = 36, nullable = false, updatable = false)
    private String userId;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @MapsId
    @JoinColumn(name = "user_id", nullable = false, foreignKey = @ForeignKey(name = "fk_user_profiles_user"))
    private User user;

    @Column(name = "full_name", length = 64)
    private String fullName;

    @Column(name = "bio", length = 150)
    private String bio;

    @Column(name = "website", length = 255)
    private String website;

    @Column(name = "avatar_url", length = 500)
    private String avatarUrl;

    @Column(name = "pronouns", length = 40)
    private String pronouns;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "account_type", length = 20, nullable = false)
    private AccountType accountType = AccountType.PERSONAL;

    @Column(name = "category", length = 60)
    private String category;

    @Builder.Default
    @Column(name = "is_private", nullable = false)
    private boolean privateAccount = false;

    @Builder.Default
    @Column(name = "is_verified", nullable = false)
    private boolean verified = false;

    @Builder.Default
    @Column(name = "posts_count", nullable = false)
    private int postsCount = 0;

    @Builder.Default
    @Column(name = "followers_count", nullable = false)
    private int followersCount = 0;

    @Builder.Default
    @Column(name = "following_count", nullable = false)
    private int followingCount = 0;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof UserProfile other)) return false;
        return userId != null && Objects.equals(userId, other.getUserId());
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
