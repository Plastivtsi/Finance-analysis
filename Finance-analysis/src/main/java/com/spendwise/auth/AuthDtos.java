package com.spendwise.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class AuthDtos {

    private AuthDtos() {}

    public record RegisterRequest(
            @NotBlank(message = "Вкажіть email") @Email(message = "Некоректна адреса електронної пошти")
            @Size(max = 254) String email,
            @NotBlank(message = "Вкажіть пароль") @Size(min = 8, max = 128, message = "Пароль має містити від 8 до 128 символів")
            String password,
            @Size(max = 100, message = "Ім’я не довше 100 символів") String displayName,
            @Size(min = 3, max = 3, message = "Код валюти має містити 3 літери") String preferredCurrency) {}

    public record RegisterResponse(UUID id, String email, String displayName, boolean emailVerificationRequired,
                                   String message) {}

    public record LoginRequest(
            @NotBlank(message = "Вкажіть email") @Email(message = "Некоректна адреса електронної пошти") String email,
            @NotBlank(message = "Вкажіть пароль") String password) {}

    public record TokenResponse(String accessToken, String tokenType, long expiresIn, UserDto user) {}

    public record TokenRequest(@NotBlank(message = "Вкажіть токен") String token) {}

    public record EmailRequest(
            @NotBlank(message = "Вкажіть email") @Email(message = "Некоректна адреса електронної пошти") String email) {}

    public record ResetPasswordRequest(
            @NotBlank(message = "Вкажіть токен") String token,
            @NotBlank(message = "Вкажіть пароль") @Size(min = 8, max = 128, message = "Пароль має містити від 8 до 128 символів")
            String newPassword) {}

    public record ChangePasswordRequest(
            @NotBlank(message = "Вкажіть поточний пароль") String currentPassword,
            @NotBlank(message = "Вкажіть новий пароль") @Size(min = 8, max = 128, message = "Пароль має містити від 8 до 128 символів")
            String newPassword) {}

    public record DeleteAccountRequest(@NotBlank(message = "Підтвердіть паролем") String password) {}

    public record UpdateProfileRequest(
            @Size(min = 1, max = 100, message = "Ім’я має містити від 1 до 100 символів") String displayName,
            @Size(min = 3, max = 3, message = "Код валюти має містити 3 літери") String preferredCurrency,
            Boolean mlConsent) {}

    public record MessageResponse(String message) {}

    public record UserDto(UUID id, String email, String displayName, String preferredCurrency, String role,
                          boolean emailVerified, boolean mlConsent, BigDecimal monthlyBudget, Instant createdAt) {
        public static UserDto of(com.spendwise.user.User u) {
            return new UserDto(u.getId(), u.getEmail(), u.getDisplayName(), u.getPreferredCurrency(), u.getRole(),
                    u.isEmailVerified(), u.isMlConsent(), u.getMonthlyBudget(), u.getCreatedAt());
        }
    }
}
