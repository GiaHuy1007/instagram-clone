package cntt.dev.backend.common.security;

import java.util.Optional;

public interface ICurrentUserProvider {

    AuthenticatedPrincipal requireCurrentUser();

    Optional<AuthenticatedPrincipal> findCurrentUser();

    default String requireCurrentUserId() {
        return requireCurrentUser().userId();
    }
}
