package cntt.dev.backend.common.crypto;

public interface IPasswordVerifier {
    boolean verify(String rawPassword, String passwordHash);
    boolean needsUpgrade(String passwordHash);
}
