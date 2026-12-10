package cntt.dev.backend.user.internal.controller;

import cntt.dev.backend.common.response.ApiResponse;
import cntt.dev.backend.user.internal.dto.CreateUserRequest;
import cntt.dev.backend.user.internal.dto.UserResponse;
import cntt.dev.backend.user.internal.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
public class UserController {
    private final UserService userService;

    @PostMapping("/registration")
    public ResponseEntity<ApiResponse<UserResponse>> registration(@RequestBody @Valid CreateUserRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.created(userService.registration(request)));
    }
}
