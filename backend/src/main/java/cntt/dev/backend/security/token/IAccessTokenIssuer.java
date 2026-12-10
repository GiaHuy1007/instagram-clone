package cntt.dev.backend.security.token;

import cntt.dev.backend.common.security.AuthenticatedPrincipal;

public interface IAccessTokenIssuer {
    IssuedAccessToken issue(AuthenticatedPrincipal principal);
}
