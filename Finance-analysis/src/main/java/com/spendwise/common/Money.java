package com.spendwise.common;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.Locale;
import java.util.Set;

/** Утиліти для роботи з грошима (BigDecimal, масштаб 2) та валютами. */
public final class Money {

    public static final Set<String> SUPPORTED_CURRENCIES =
            Set.of("UAH", "USD", "EUR", "PLN", "GBP", "CZK", "CHF", "CAD", "JPY", "TRY", "HUF", "RON", "SEK", "NOK", "DKK");

    private Money() {}

    public static BigDecimal of(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }

    public static BigDecimal zero() {
        return BigDecimal.ZERO.setScale(2, RoundingMode.UNNECESSARY);
    }

    public static long toCents(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact();
    }

    public static BigDecimal fromCents(long cents) {
        return BigDecimal.valueOf(cents, 2);
    }

    /** Перевіряє, що сума має не більше двох знаків після коми. */
    public static boolean hasValidScale(BigDecimal value) {
        return value.stripTrailingZeros().scale() <= 2;
    }

    public static String normalizeCurrency(String code) {
        if (code == null) return null;
        String upper = code.trim().toUpperCase(Locale.ROOT);
        try {
            Currency.getInstance(upper);
        } catch (IllegalArgumentException e) {
            throw ApiException.fieldError("currency", "Невідомий код валюти ISO 4217: " + code);
        }
        if (!SUPPORTED_CURRENCIES.contains(upper)) {
            throw ApiException.fieldError("currency", "Валюта " + upper + " не підтримується.");
        }
        return upper;
    }

    public static void requirePositive(String field, BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            throw ApiException.fieldError(field, "Сума має бути більшою за 0.");
        }
        if (!hasValidScale(amount)) {
            throw ApiException.fieldError(field, "Сума може мати не більше двох знаків після коми.");
        }
        if (amount.compareTo(new BigDecimal("999999999999.99")) > 0) {
            throw ApiException.fieldError(field, "Сума занадто велика.");
        }
    }
}
