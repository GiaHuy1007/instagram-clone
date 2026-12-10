package cntt.dev.backend.common.crypto;

public interface ISecretCipher {
    String encrypt(String plaintext);
    String decrypt(String ciphertext);
}
