package com.spendwise.auth;

import com.spendwise.auth.AuthDtos.*;
import com.spendwise.config.AppProperties;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Auth", description = "Реєстрація, вхід, підтвердження email та відновлення пароля")
@SecurityRequirements
public class AuthController {

    public static final String REFRESH_COOKIE = "sw_refresh";

    private final AuthService authService;
    private final AppProperties props;

    public AuthController(AuthService authService, AppProperties props) {
        this.authService = authService;
        this.props = props;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Реєстрація за email і паролем (FR-01)")
    public RegisterResponse register(@Valid @RequestBody RegisterRequest req) {
        return authService.register(req);
    }

    @PostMapping("/verify-email")
    @Operation(summary = "Підтвердження адреси email за токеном з листа")
    public UserDto verifyEmail(@Valid @RequestBody TokenRequest req) {
        return authService.verifyEmail(req.token());
    }

    @PostMapping("/resend-verification")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Повторно надіслати лист підтвердження")
    public MessageResponse resend(@Valid @RequestBody EmailRequest req) {
        authService.resendVerification(req.email());
        return new MessageResponse("Якщо акаунт існує і не підтверджений, ми надіслали новий лист.");
    }

    @PostMapping("/login")
    @Operation(summary = "Вхід (FR-02). Повертає access-токен; refresh-токен — у httpOnly cookie")
    public TokenResponse login(@Valid @RequestBody LoginRequest req, HttpServletRequest request,
                               HttpServletResponse response) {
        AuthService.IssuedTokens tokens = authService.login(req);
        setRefreshCookie(request, response, tokens.refreshToken(), props.jwt().refreshTokenTtl());
        return tokens.response();
    }

    @PostMapping("/refresh")
    @Operation(summary = "Оновити access-токен (ротація refresh-токена)")
    public TokenResponse refresh(@CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken,
                                 HttpServletRequest request, HttpServletResponse response) {
        try {
            AuthService.IssuedTokens tokens = authService.refresh(refreshToken);
            setRefreshCookie(request, response, tokens.refreshToken(), props.jwt().refreshTokenTtl());
            return tokens.response();
        } catch (RuntimeException e) {
            setRefreshCookie(request, response, "", Duration.ZERO);
            throw e;
        }
    }

    @PostMapping("/logout")
    @Operation(summary = "Вихід: відкликання refresh-токена")
    public ResponseEntity<Void> logout(@CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken,
                                       HttpServletRequest request, HttpServletResponse response) {
        authService.logout(refreshToken);
        setRefreshCookie(request, response, "", Duration.ZERO);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/forgot-password")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Запит на відновлення пароля (лист із посиланням)")
    public MessageResponse forgot(@Valid @RequestBody EmailRequest req) {
        authService.forgotPassword(req.email());
        return new MessageResponse("Якщо акаунт з такою адресою існує, ми надіслали інструкції з відновлення.");
    }

    @PostMapping("/reset-password")
    @Operation(summary = "Встановлення нового пароля за токеном")
    public MessageResponse reset(@Valid @RequestBody ResetPasswordRequest req) {
        authService.resetPassword(req);
        return new MessageResponse("Пароль змінено. Тепер ви можете увійти з новим паролем.");
    }

    public static void setRefreshCookie(HttpServletRequest request, HttpServletResponse response, String value,
                                  Duration maxAge) {
        boolean secure = request.isSecure() || "https".equalsIgnoreCase(request.getHeader("X-Forwarded-Proto"));
        ResponseCookie cookie = ResponseCookie.from(REFRESH_COOKIE, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite("Strict")
                .path("/api/auth")
                .maxAge(maxAge)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }
}
