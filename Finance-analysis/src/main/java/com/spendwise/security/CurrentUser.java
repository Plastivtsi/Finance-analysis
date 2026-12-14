package com.spendwise.security;

import com.spendwise.common.ApiException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.UUID;

/** Доступ до поточного користувача з SecurityContext. */
public final class CurrentUser {

    private CurrentUser() {}

    public static AuthUser get() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthUser user)) {
            throw ApiException.unauthorized("AUTHENTICATION_REQUIRED", "Потрібно увійти в систему.");
        }
        return user;
    }

    public static UUID id() {
        return get().id();
    }
}
