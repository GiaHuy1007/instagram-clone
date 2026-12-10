package cntt.dev.backend.auth.internal.dto;

import cntt.dev.backend.user.internal.dto.UserResponse;
import cntt.dev.backend.user.internal.entity.User;

import java.time.Instant;

public record LoginResponse(
        String tokenType,
        String accessToken,
        Instant accessTokenExpiresAt,
        String refreshToken,
        Instant refreshTokenExpiresAt,
        UserResponse user
) {
    public static LoginResponse of(
            String accessToken,
            Instant accessTokenExpiresAt,
            String refreshToken,
            Instant refreshTokenExpiresAt,
            User user
    ) {
        return new LoginResponse(
                "Bearer",
                accessToken,
                accessTokenExpiresAt,
                refreshToken,
                refreshTokenExpiresAt,
                UserResponse.from(user)
        );
    }
}