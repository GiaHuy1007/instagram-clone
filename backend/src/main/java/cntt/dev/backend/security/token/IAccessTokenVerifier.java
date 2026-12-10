package cntt.dev.backend.security.token;

public interface IAccessTokenVerifier {
    AccessTokenClaims verifyAndParse(String rawJwt);
}
