package cntt.dev.backend.security.token;

public interface IRefreshTokenGenerator {
    IssuedRefreshToken generate();
}
