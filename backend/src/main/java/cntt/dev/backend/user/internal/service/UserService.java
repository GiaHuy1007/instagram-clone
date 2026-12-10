package cntt.dev.backend.user.internal.service;

import cntt.dev.backend.user.internal.dto.CreateUserRequest;
import cntt.dev.backend.user.internal.dto.UserResponse;

public interface UserService {
    UserResponse registration(CreateUserRequest request);
}
