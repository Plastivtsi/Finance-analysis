package com.spendwise.expense;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Рядок «книги» користувача для аналітики: особиста витрата або частка групової (FR-18). */
public record LedgerRow(UUID expenseId, LocalDate date, BigDecimal amount, UUID categoryId, String description,
                        UUID groupId, BigDecimal fullAmount) {}
