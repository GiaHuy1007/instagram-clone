package cntt.dev.backend.common.crypto;

public interface ITokenDigester {
    String sha256Hex(String rawToken);
}
