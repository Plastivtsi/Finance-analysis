package com.spendwise.expense;

import com.spendwise.budget.BudgetService;
import com.spendwise.category.CategoryService.CategoryRef;
import com.spendwise.ml.SuggestionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class ExpenseDtos {

    private ExpenseDtos() {}

    public record ExpenseRequest(
            @NotNull(message = "Вкажіть суму") @Positive(message = "Сума має бути більшою за 0")
            @Digits(integer = 12, fraction = 2, message = "Не більше двох знаків після коми") BigDecimal amount,
            @Size(min = 3, max = 3, message = "Код валюти має містити 3 літери") String currency,
            @NotBlank(message = "Вкажіть опис") @Size(max = 500, message = "Опис не довше 500 символів") String description,
            @NotNull(message = "Вкажіть дату") LocalDate date,
            UUID categoryId) {}

    public record UpdateExpenseRequest(
            @Positive(message = "Сума має бути більшою за 0")
            @Digits(integer = 12, fraction = 2, message = "Не більше двох знаків після коми") BigDecimal amount,
            @Size(min = 3, max = 3, message = "Код валюти має містити 3 літери") String currency,
            @Size(min = 1, max = 500, message = "Опис має містити від 1 до 500 символів") String description,
            LocalDate date,
            UUID categoryId,
            Boolean clearCategory,
            @NotNull(message = "Вкажіть expectedVersion — версію, яку ви редагуєте") Long expectedVersion) {}

    public record BatchRequest(
            @NotEmpty(message = "Додайте хоча б одну витрату") @Size(max = 50, message = "Не більше 50 витрат за раз")
            List<@Valid ExpenseRequest> items) {}

    public record NaturalTextRequest(
            @NotBlank(message = "Введіть текст") @Size(min = 3, max = 2000, message = "Текст має містити від 3 до 2000 символів")
            String text,
            /** Локальна дата клієнта (для «сьогодні»/«вчора» у його часовому поясі). */
            LocalDate today) {}

    public record PredictionDto(UUID suggestedCategoryId, String suggestedCategoryName, double confidence,
                                String modelVersion, Boolean accepted) {}

    public record ExpenseDto(UUID id, BigDecimal amount, String currency, String description, LocalDate date,
                             UUID categoryId, CategoryRef category, long version, Instant createdAt, Instant updatedAt,
                             PredictionDto prediction, UUID classificationJobId,
                             List<BudgetService.Warning> budgetWarnings) {}

    public record PageDto<T>(List<T> items, long total, int limit, int offset) {}

    public record GroupShareDto(UUID expenseId, UUID groupId, String groupName, String description, LocalDate date,
                                BigDecimal shareAmount, BigDecimal fullAmount, String currency, CategoryRef category,
                                UUID payerId, String payerName) {}

    public record NaturalDraft(String description, BigDecimal amount, String currency, LocalDate date,
                               String sourceText, SuggestionService.Suggestion suggestion) {}

    public record NaturalResponse(List<NaturalDraft> items, String modelVersion, boolean mlAvailable) {}

    public record ClassifyAllResponse(int queued, List<UUID> jobIds) {}
}
