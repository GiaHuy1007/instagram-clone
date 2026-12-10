package cntt.dev.backend.user.internal.service;

import cntt.dev.backend.user.internal.dto.CreateUserRequest;
import cntt.dev.backend.user.internal.dto.UserResponse;
import cntt.dev.backend.user.internal.entity.Role;
import cntt.dev.backend.user.internal.entity.RoleName;
import cntt.dev.backend.user.internal.entity.User;
import cntt.dev.backend.user.internal.repository.RoleRepository;
import cntt.dev.backend.user.internal.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Service
@RequiredArgsConstructor
@Slf4j
public class UserServiceImpl implements UserService {
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordHasher passwordHasher;

    @Override
    @Transactional
    public UserResponse registration(CreateUserRequest request) {
        String normalizedEmail = normalizeLower(request.email());
        String normalizedPhone = trimToNull(request.phone());
        String normalizedUsername = normalizeLower(request.username());

        if (normalizedEmail == null && normalizedPhone == null) {
            throw new IllegalArgumentException("Either email or phone is required");
        }
        if (userRepository.existsByUsernameIgnoreCase(normalizedUsername)) {
            log.warn("Username already exists: {}", normalizedUsername);
            throw new RuntimeException("Username already exists");
        }
        if (normalizedEmail != null && userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            log.warn("Email already exists");
            throw new RuntimeException("Email already exists");
        }
        if (normalizedPhone != null && userRepository.existsByPhone(normalizedPhone)) {
            log.warn("Phone already exists");
            throw new RuntimeException("Phone already exists");
        }

        Role defaultRole = roleRepository.findByDefaultRoleTrue()
                .or(() -> roleRepository.findByCode(RoleName.USER.name()))
                .orElseThrow(() -> new IllegalStateException("Default role USER not found"));

        String hash = passwordHasher.hash(request.password());

        User user = User.register(
                normalizedUsername,
                normalizedEmail,
                normalizedPhone,
                hash,
                trimToNull(request.fullName()),
                trimToNull(request.avatarUrl()),
                request.gender(),
                request.dateOfBirth(),
                defaultRole
        );

        user = userRepository.save(user);
        return UserResponse.from(user);
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String normalizeLower(String value) {
        String trimmed = trimToNull(value);
        return trimmed == null ? null : trimmed.toLowerCase(Locale.ROOT);
    }
}
