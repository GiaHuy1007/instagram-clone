package cntt.dev.backend.user.internal.entity;

import java.util.Locale;

public enum Gender {
    MALE,
    FEMALE,
    CUSTOM,
    PREFER_NOT_TO_SAY;

    public static Gender from(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return switch (value.trim().toUpperCase(Locale.ROOT)) {
            case "MALE" -> MALE;
            case "FEMALE" -> FEMALE;
            case "CUSTOM", "OTHER" -> CUSTOM;
            default -> PREFER_NOT_TO_SAY;
        };
    }
}
