package cntt.dev.backend.common.crypto;

public interface IPasswordHasher {
    String hash(String rawPassword);
}
