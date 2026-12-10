package cntt.dev.backend.user.internal.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public record CreateUserRequest(
        @Email @Size(max = 255) String email,
        @Size(min = 7, max = 20) String phone,
        @NotBlank @Size(min = 8, max = 72) String password,
        @NotBlank
        @Size(min = 1, max = 30)
        @Pattern(
                regexp = "^(?!\\.)(?!.*\\.\\.)[a-zA-Z0-9._]{1,30}(?<!\\.)$",
                message = "Username may only contain letters, numbers, underscores, and periods without leading, trailing, or consecutive periods"
        )
        String username,
        @Size(max = 64) String fullName,
        @Size(max = 500) String avatarUrl,
        String gender,
        @Past LocalDate dateOfBirth
) {
    @AssertTrue(message = "Either email or phone is required")
    public boolean hasContact() {
        return (email != null && !email.isBlank()) || (phone != null && !phone.isBlank());
    }
}
