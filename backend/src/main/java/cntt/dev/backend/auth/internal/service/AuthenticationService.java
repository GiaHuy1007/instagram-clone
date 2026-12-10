package cntt.dev.backend.auth.internal.service;

import cntt.dev.backend.auth.internal.dto.LoginRequest;
import cntt.dev.backend.auth.internal.dto.LoginResponse;

public interface AuthenticationService {
    LoginResponse login(LoginRequest request, String userAgent, String ip);
}
