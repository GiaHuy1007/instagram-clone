package cntt.dev.backend.common.crypto;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Map;

@Configuration
public class CryptoConfig {
    public static final String ACTIVE_ENCODER_ID = "bcrypt";
    public static final int BCRYPT_STRENGTH = 12;

    @Bean
    public DelegatingPasswordCryptoAdapter delegatingPasswordCryptoAdapter() {
        return new DelegatingPasswordCryptoAdapter(createDelegatingPasswordEncoder(BCRYPT_STRENGTH));
    }

    static PasswordEncoder createDelegatingPasswordEncoder(int bcryptStrength) {
        PasswordEncoder bcrypt = new BCryptPasswordEncoder(bcryptStrength);
        DelegatingPasswordEncoder delegating = new DelegatingPasswordEncoder(
                ACTIVE_ENCODER_ID,
                Map.of(ACTIVE_ENCODER_ID, bcrypt)
        );
        // Allow verifying legacy unprefixed BCrypt hashes while flagging them for upgrade
        delegating.setDefaultPasswordEncoderForMatches(bcrypt);
        return delegating;
    }
}
