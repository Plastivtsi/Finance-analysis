package com.spendwise.security;

import java.util.UUID;

/** Автентифікований користувач (principal), отриманий з access-токена. */
public record AuthUser(UUID id, String email, String role) {
    public boolean isSystemAdmin() {
        return "ADMIN".equals(role);
    }
}
