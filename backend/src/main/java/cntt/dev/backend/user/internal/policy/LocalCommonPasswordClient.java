// 3. LocalCommonPasswordClient.java (bản tạm chạy offline, sau thay bằng HaveIBeenPwned API)
package cntt.dev.backend.user.internal.policy;

import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class LocalCommonPasswordClient implements IBreachedPasswordClient {

    // shortcut: static top-weak list; replace with HIBP k-anonymity client before production
    private static final Set<String> COMMON_PASSWORDS = Set.of(
            "password", "password123", "12345678", "qwerty123", "admin123", "letmein123"
    );

    @Override
    public boolean isBreached(String rawPassword) {
        return COMMON_PASSWORDS.contains(rawPassword.toLowerCase());
    }
}