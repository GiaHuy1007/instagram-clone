package cntt.dev.backend.user.internal.controller;

import cntt.dev.backend.auth.internal.dto.LoginRequest;
import cntt.dev.backend.auth.internal.dto.LoginResponse;
import cntt.dev.backend.auth.internal.service.AuthenticationService;
import cntt.dev.backend.common.response.ApiResponse;
import cntt.dev.backend.common.web.ClientContext;
import cntt.dev.backend.common.web.IClientContextResolver;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Bộ điều khiển REST xử lý các nghiệp vụ xác thực (đăng nhập, đăng xuất) cho hệ thống IAM.
 */
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthenticationController {
    private final AuthenticationService authenticationService;
    private final IClientContextResolver clientContextResolver;

    @PostMapping("/login")
    public ResponseEntity<ApiResponse<LoginResponse>> login(
            @Valid @RequestBody LoginRequest loginRequest,
            HttpServletRequest request
    ) {
        ClientContext clientContext = clientContextResolver.resolve(request);
        return ResponseEntity.status(HttpStatus.OK)
                .body(ApiResponse.ok(authenticationService.login(
                        loginRequest,
                        clientContext.userAgent(),
                        clientContext.ipAddress()
                )));
    }

    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<LoginResponse>> logout(@Valid @RequestBody LoginRequest loginRequest) {
        // shortcut: placeholder until module 04 (auth) replaces legacy AuthenticationController
        throw new UnsupportedOperationException("Logout endpoint is not implemented yet");
    }
}
