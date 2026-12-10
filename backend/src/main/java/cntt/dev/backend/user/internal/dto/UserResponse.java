package cntt.dev.backend.user.internal.dto;

import cntt.dev.backend.user.internal.entity.User;
import cntt.dev.backend.user.internal.entity.UserProfile;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;

public record UserResponse(
        String id,
        String username,
        String email,
        String phone,
        String fullName,
        String bio,
        String website,
        String avatarUrl,
        String pronouns,
        String accountType,
        String category,
        boolean isPrivate,
        boolean isVerified,
        int postsCount,
        int followersCount,
        int followingCount,
        String gender,
        LocalDate dateOfBirth,
        Set<String> roles,
        String status,
        Instant createdAt,
        Instant updatedAt
) {

    public static UserResponse from(User user) {
        if (user == null) {
            return null;
        }
        UserProfile profile = user.getProfile();
        return new UserResponse(
                user.getId(),
                user.getUsername(),
                user.getEmail(),
                user.getPhone(),
                profile != null ? profile.getFullName() : null,
                profile != null ? profile.getBio() : null,
                profile != null ? profile.getWebsite() : null,
                profile != null ? profile.getAvatarUrl() : null,
                profile != null ? profile.getPronouns() : null,
                profile != null && profile.getAccountType() != null ? profile.getAccountType().name() : null,
                profile != null ? profile.getCategory() : null,
                profile != null && profile.isPrivateAccount(),
                profile != null && profile.isVerified(),
                profile != null ? profile.getPostsCount() : 0,
                profile != null ? profile.getFollowersCount() : 0,
                profile != null ? profile.getFollowingCount() : 0,
                user.getGender() != null ? user.getGender().name() : null,
                user.getDateOfBirth(),
                Set.copyOf(user.getRoleCodes()),
                user.getStatus() != null ? user.getStatus().name() : null,
                user.getCreatedAt(),
                user.getUpdatedAt()
        );
    }
}
