package com.spendwise.auth;

import com.spendwise.auth.AuthDtos.*;
import com.spendwise.common.ApiException;
import com.spendwise.common.Money;
import com.spendwise.common.Tokens;
import com.spendwise.config.AppProperties;
import com.spendwise.mail.MailService;
import com.spendwise.security.JwtService;
import com.spendwise.user.User;
import com.spendwise.user.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * FR-01, FR-02: реєстрація з підтвердженням email, вхід/вихід, відновлення пароля.
 * Access-токени короткоживучі (JWT), refresh-токени ротуються з виявленням повторного використання.
 */
@Service
public class AuthService {

    private static final Duration VERIFY_TTL = Duration.ofHours(48);
    private static final Duration RESET_TTL = Duration.ofMinutes(30);
    /** Вікно, у якому одночасні оновлення з кількох вкладок не вважаються атакою. */
    private static final Duration REUSE_GRACE = Duration.ofSeconds(15);

    private final UserRepository users;
    private final AuthRepositories.EmailTokenRepository emailTokens;
    private final AuthRepositories.RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final MailService mailService;
    private final AppProperties props;

    public AuthService(UserRepository users, AuthRepositories.EmailTokenRepository emailTokens,
                       AuthRepositories.RefreshTokenRepository refreshTokens, PasswordEncoder passwordEncoder,
                       JwtService jwtService, MailService mailService, AppProperties props) {
        this.users = users;
        this.emailTokens = emailTokens;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.mailService = mailService;
        this.props = props;
    }

    /** Пара токенів: access (у тілі відповіді) та refresh (у httpOnly cookie). */
    public record IssuedTokens(TokenResponse response, String refreshToken) {}

    public static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    @Transactional
    public RegisterResponse register(RegisterRequest req) {
        String email = normalizeEmail(req.email());
        if (users.existsByEmail(email)) {
            throw ApiException.conflict("EMAIL_ALREADY_REGISTERED", "Користувач з таким email вже зареєстрований.");
        }
        validatePasswordStrength(req.password(), "password");
        User user = new User();
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(req.password()));
        String name = req.displayName() == null || req.displayName().isBlank()
                ? email.substring(0, email.indexOf('@')) : req.displayName().trim();
        user.setDisplayName(name);
        user.setPreferredCurrency(req.preferredCurrency() == null ? "UAH" : Money.normalizeCurrency(req.preferredCurrency()));
        boolean verificationRequired = props.security().requireEmailVerification();
        user.setEmailVerified(!verificationRequired);
        try {
            users.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("EMAIL_ALREADY_REGISTERED", "Користувач з таким email вже зареєстрований.");
        }
        if (verificationRequired) {
            sendVerificationEmail(user);
        }
        return new RegisterResponse(user.getId(), user.getEmail(), user.getDisplayName(), verificationRequired,
                verificationRequired ? "Ми надіслали лист для підтвердження адреси. Перейдіть за посиланням у листі."
                        : "Реєстрацію завершено.");
    }

    private void sendVerificationEmail(User user) {
        emailTokens.invalidateAll(user.getId(), EmailToken.VERIFY_EMAIL, Instant.now());
        String token = Tokens.randomToken();
        emailTokens.save(new EmailToken(user.getId(), EmailToken.VERIFY_EMAIL, Tokens.sha256(token),
                Instant.now().plus(VERIFY_TTL)));
        String url = mailService.link("/verify-email?token=" + token);
        mailService.send(user.getEmail(), "Підтвердіть адресу електронної пошти — SpendWise",
                "Вітаємо, " + user.getDisplayName() + "!\n\nДякуємо за реєстрацію в SpendWise. "
                        + "Щоб активувати акаунт, підтвердіть адресу електронної пошти. Посилання дійсне 48 годин.",
                url, "Підтвердити email");
    }

    @Transactional
    public void resendVerification(String rawEmail) {
        users.findByEmail(normalizeEmail(rawEmail))
                .filter(u -> !u.isEmailVerified() && u.isActive())
                .ifPresent(this::sendVerificationEmail);
    }

    @Transactional
    public UserDto verifyEmail(String token) {
        EmailToken t = emailTokens.findByTokenHash(Tokens.sha256(token))
                .filter(x -> EmailToken.VERIFY_EMAIL.equals(x.getPurpose()))
                .orElseThrow(() -> ApiException.badRequest("INVALID_TOKEN", "Посилання недійсне."));
        User user = users.findById(t.getUserId()).orElseThrow(() -> ApiException.notFound("Користувача не знайдено."));
        if (user.isEmailVerified()) {
            return UserDto.of(user);
        }
        if (!t.isUsable(Instant.now())) {
            throw ApiException.badRequest("TOKEN_EXPIRED", "Термін дії посилання минув. Запросіть новий лист.");
        }
        t.setUsedAt(Instant.now());
        user.setEmailVerified(true);
        return UserDto.of(user);
    }

    @Transactional
    public IssuedTokens login(LoginRequest req) {
        User user = users.findByEmail(normalizeEmail(req.email()))
                .filter(User::isActive)
                .orElse(null);
        if (user == null || !passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            throw ApiException.unauthorized("INVALID_CREDENTIALS", "Невірний email або пароль.");
        }
        if (!user.isEmailVerified()) {
            throw ApiException.forbidden("EMAIL_NOT_VERIFIED",
                    "Адресу електронної пошти не підтверджено. Перевірте пошту або надішліть лист повторно.");
        }
        return issueTokens(user, UUID.randomUUID());
    }

    private IssuedTokens issueTokens(User user, UUID familyId) {
        String refresh = Tokens.randomToken();
        RefreshToken rt = refreshTokens.save(new RefreshToken(user.getId(), familyId, Tokens.sha256(refresh),
                Instant.now().plus(props.jwt().refreshTokenTtl())));
        String access = jwtService.issueAccessToken(user.getId(), user.getEmail(), user.getRole());
        return new IssuedTokens(new TokenResponse(access, "Bearer", jwtService.accessTokenTtlSeconds(), UserDto.of(user)),
                refresh);
    }

    /**
     * Ротація refresh-токена. Повторне використання вже замінленого токена означає можливу крадіжку —
     * уся «родина» токенів відкликається.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public IssuedTokens refresh(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw ApiException.unauthorized("REFRESH_TOKEN_MISSING", "Сесію завершено. Увійдіть знову.");
        }
        RefreshToken current = refreshTokens.findByTokenHash(Tokens.sha256(refreshToken))
                .orElseThrow(() -> ApiException.unauthorized("INVALID_REFRESH_TOKEN", "Сесію завершено. Увійдіть знову."));
        Instant now = Instant.now();
        boolean benignRace = current.getRevokedAt() != null && current.getReplacedBy() != null
                && current.getRevokedAt().isAfter(now.minus(REUSE_GRACE));
        if (current.getRevokedAt() != null && !benignRace) {
            refreshTokens.revokeFamily(current.getFamilyId(), now);
            throw ApiException.unauthorized("REFRESH_TOKEN_REUSED", "Сесію завершено з міркувань безпеки. Увійдіть знову.");
        }
        if (current.getExpiresAt().isBefore(now)) {
            throw ApiException.unauthorized("REFRESH_TOKEN_EXPIRED", "Сесія завершилась. Увійдіть знову.");
        }
        User user = users.findById(current.getUserId()).filter(User::isActive)
                .orElseThrow(() -> ApiException.unauthorized("INVALID_REFRESH_TOKEN", "Сесію завершено. Увійдіть знову."));
        IssuedTokens issued = issueTokens(user, current.getFamilyId());
        if (current.getRevokedAt() == null) {
            current.setRevokedAt(now);
            refreshTokens.findByTokenHash(Tokens.sha256(issued.refreshToken()))
                    .ifPresent(next -> current.setReplacedBy(next.getId()));
        }
        return issued;
    }

    @Transactional
    public void logout(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) return;
        refreshTokens.findByTokenHash(Tokens.sha256(refreshToken))
                .ifPresent(t -> refreshTokens.revokeFamily(t.getFamilyId(), Instant.now()));
    }

    @Transactional
    public void logoutEverywhere(UUID userId) {
        refreshTokens.revokeAllForUser(userId, Instant.now());
    }

    @Transactional
    public void forgotPassword(String rawEmail) {
        Optional<User> found = users.findByEmail(normalizeEmail(rawEmail)).filter(User::isActive);
        // Відповідь однакова незалежно від існування акаунта (захист від перебору адрес).
        found.ifPresent(user -> {
            emailTokens.invalidateAll(user.getId(), EmailToken.RESET_PASSWORD, Instant.now());
            String token = Tokens.randomToken();
            emailTokens.save(new EmailToken(user.getId(), EmailToken.RESET_PASSWORD, Tokens.sha256(token),
                    Instant.now().plus(RESET_TTL)));
            mailService.send(user.getEmail(), "Відновлення пароля — SpendWise",
                    "Ви (або хтось інший) запросили відновлення пароля до акаунта SpendWise.\n"
                            + "Посилання дійсне 30 хвилин. Якщо це були не ви — просто проігноруйте лист.",
                    mailService.link("/reset-password?token=" + token), "Встановити новий пароль");
        });
    }

    @Transactional
    public void resetPassword(ResetPasswordRequest req) {
        EmailToken t = emailTokens.findByTokenHash(Tokens.sha256(req.token()))
                .filter(x -> EmailToken.RESET_PASSWORD.equals(x.getPurpose()))
                .orElseThrow(() -> ApiException.badRequest("INVALID_TOKEN", "Посилання для відновлення недійсне."));
        if (!t.isUsable(Instant.now())) {
            throw ApiException.badRequest("TOKEN_EXPIRED", "Термін дії посилання минув або його вже використано.");
        }
        validatePasswordStrength(req.newPassword(), "newPassword");
        User user = users.findById(t.getUserId()).filter(User::isActive)
                .orElseThrow(() -> ApiException.notFound("Користувача не знайдено."));
        user.setPasswordHash(passwordEncoder.encode(req.newPassword()));
        user.setEmailVerified(true); // користувач підтвердив володіння поштою
        t.setUsedAt(Instant.now());
        refreshTokens.revokeAllForUser(user.getId(), Instant.now());
    }

    @Transactional
    public void changePassword(UUID userId, ChangePasswordRequest req) {
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound("Користувача не знайдено."));
        if (!passwordEncoder.matches(req.currentPassword(), user.getPasswordHash())) {
            throw ApiException.fieldError("currentPassword", "Поточний пароль невірний.");
        }
        validatePasswordStrength(req.newPassword(), "newPassword");
        user.setPasswordHash(passwordEncoder.encode(req.newPassword()));
    }

    public boolean passwordMatches(User user, String raw) {
        return passwordEncoder.matches(raw, user.getPasswordHash());
    }

    static void validatePasswordStrength(String password, String field) {
        boolean hasLetter = password.chars().anyMatch(Character::isLetter);
        boolean hasDigit = password.chars().anyMatch(Character::isDigit);
        if (!hasLetter || !hasDigit) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "Помилка перевірки даних",
                    "Пароль має містити літери та цифри.",
                    java.util.Map.of(field, java.util.List.of("Пароль має містити щонайменше одну літеру та одну цифру.")),
                    null);
        }
    }

    @Scheduled(cron = "0 15 3 * * *")
    @Transactional
    public void cleanupExpiredTokens() {
        refreshTokens.deleteExpired(Instant.now().minus(Duration.ofDays(1)));
    }
}
