package com.spendwise.user;

import com.spendwise.auth.AuthController;
import com.spendwise.auth.AuthDtos.*;
import com.spendwise.auth.AuthService;
import com.spendwise.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;

@RestController
@RequestMapping("/api/me")
@Tag(name = "Profile", description = "Профіль користувача (FR-03)")
public class ProfileController {

    private final ProfileService profiles;
    private final AuthService auth;

    public ProfileController(ProfileService profiles, AuthService auth) {
        this.profiles = profiles;
        this.auth = auth;
    }

    @GetMapping
    @Operation(summary = "Поточний користувач і коротка статистика")
    public ProfileService.ProfileDto me() {
        return profiles.get(CurrentUser.id());
    }

    @PutMapping
    @Operation(summary = "Оновити ім’я, основну валюту, згоду на використання даних для ML")
    public UserDto update(@Valid @RequestBody UpdateProfileRequest req) {
        return profiles.update(CurrentUser.id(), req);
    }

    @PostMapping("/password")
    @Operation(summary = "Змінити пароль (усі сесії буде завершено)")
    public MessageResponse changePassword(@Valid @RequestBody ChangePasswordRequest req,
                                          HttpServletRequest request, HttpServletResponse response) {
        profiles.changePassword(CurrentUser.id(), req);
        AuthController.setRefreshCookie(request, response, "", Duration.ZERO);
        return new MessageResponse("Пароль змінено. Увійдіть знову з новим паролем.");
    }

    @PostMapping("/logout-all")
    @Operation(summary = "Вийти на всіх пристроях")
    public ResponseEntity<Void> logoutAll(HttpServletRequest request, HttpServletResponse response) {
        auth.logoutEverywhere(CurrentUser.id());
        AuthController.setRefreshCookie(request, response, "", Duration.ZERO);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping
    @Operation(summary = "Видалити акаунт (особисті дані видаляються, участь у групах анонімізується)")
    public ResponseEntity<Void> delete(@Valid @RequestBody DeleteAccountRequest req,
                                       HttpServletRequest request, HttpServletResponse response) {
        profiles.delete(CurrentUser.id(), req.password());
        AuthController.setRefreshCookie(request, response, "", Duration.ZERO);
        return ResponseEntity.noContent().build();
    }
}
