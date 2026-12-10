package cntt.dev.backend.auth.internal.service;

import cntt.dev.backend.auth.internal.dto.LoginRequest;
import cntt.dev.backend.auth.internal.dto.LoginResponse;
import cntt.dev.backend.security.token.IAccessTokenIssuer;
import cntt.dev.backend.user.internal.entity.User;
import cntt.dev.backend.user.internal.repository.UserRepository;
import cntt.dev.backend.security.token.IssuedAccessToken;
import cntt.dev.backend.security.token.IssuedRefreshToken;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthenticationServiceImpl implements AuthenticationService {
    private final PasswordHasher passwordHasher;
    private final UserRepository userRepository;
    private final IAccessTokenIssuer iAccessTokenIssuer;

    @Override
    @Transactional(readOnly = true)
    public LoginResponse login(LoginRequest request, String userAgent, String ip) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findWithDetailsByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new RuntimeException("Invalid email or password"));

        if (!passwordHasher.verify(request.password(), user.getPasswordHash())) {
            throw new RuntimeException("Invalid email or password");
        }
        if (!user.isActive()) {
            throw new RuntimeException("Account is locked");
        }

        UserPrincipal principal = new UserPrincipal(
                user.getId(),
                user.getEmail(),
                user.getUsername(),
                user.getRoleCodes()
        );

        IssuedRefreshToken issuedRefreshToken = iAccessTokenIssuer.generateRefreshToken();
        IssuedAccessToken issuedAccessToken = iAccessTokenIssuer.generateAccessToken(principal);

        log.info("Login successful {}", user.getId());

        return LoginResponse.of(
                issuedAccessToken.token(),
                issuedAccessToken.expiresAt(),
                issuedRefreshToken.token(),
                issuedRefreshToken.expiresAt(),
                user
        );
    }
}
