package com.spendwise.expense;

import com.spendwise.expense.ExpenseDtos.*;
import com.spendwise.ml.ClassificationJobService;
import com.spendwise.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/expenses")
@Tag(name = "Expenses", description = "Особисті витрати (FR-04 – FR-06)")
public class ExpenseController {

    private final ExpenseService service;
    private final GroupShareQueryService shareQuery;

    public ExpenseController(ExpenseService service, GroupShareQueryService shareQuery) {
        this.service = service;
        this.shareQuery = shareQuery;
    }

    @GetMapping
    @Operation(summary = "Історія особистих витрат з фільтрами та пагінацією")
    public PageDto<ExpenseDto> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @Parameter(description = "UUID категорії або 'none' — без категорії") @RequestParam(required = false) String categoryId,
            @Parameter(description = "Пошук в описі") @RequestParam(required = false) String q,
            @RequestParam(required = false) BigDecimal minAmount,
            @RequestParam(required = false) BigDecimal maxAmount,
            @Parameter(description = "date_desc | date_asc | amount_desc | amount_asc") @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return service.list(CurrentUser.id(), dateFrom, dateTo, categoryId, q, minAmount, maxAmount, sort, limit, offset);
    }

    @PostMapping
    @Operation(summary = "Нова витрата (FR-04). Підтримує заголовок Idempotency-Key (CF-01)")
    public ResponseEntity<?> create(@Valid @RequestBody ExpenseRequest req,
                                    @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return ResponseEntity.status(HttpStatus.CREATED).body(service.create(CurrentUser.id(), req));
        }
        IdempotencyService.Result r = service.createIdempotent(CurrentUser.id(), idempotencyKey.trim(), req);
        return ResponseEntity.status(r.status())
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotent-Replayed", String.valueOf(r.replayed()))
                .body(r.body());
    }

    @PostMapping("/batch")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Створити кілька витрат однією транзакцією (після розбору тексту)")
    public List<ExpenseDto> batch(@Valid @RequestBody BatchRequest req) {
        return service.createBatch(CurrentUser.id(), req);
    }

    @PostMapping("/natural-language")
    @Operation(summary = "Розбір витрат з тексту природною мовою (чернетки для підтвердження)")
    public NaturalResponse natural(@Valid @RequestBody NaturalTextRequest req) {
        return service.parseNatural(CurrentUser.id(), req.text(), req.today());
    }

    @GetMapping("/group-shares")
    @Operation(summary = "Мої частки в групових витратах (FR-18)")
    public List<GroupShareDto> groupShares(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo) {
        return shareQuery.myShares(CurrentUser.id(), dateFrom, dateTo);
    }

    @PostMapping("/classify-uncategorized")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Поставити у чергу класифікацію всіх витрат без категорії")
    public ClassifyAllResponse classifyAll() {
        return service.classifyUncategorized(CurrentUser.id());
    }

    @GetMapping("/{expenseId}")
    @Operation(summary = "Деталі витрати")
    public ExpenseDto get(@PathVariable UUID expenseId) {
        return service.get(CurrentUser.id(), expenseId);
    }

    @PutMapping("/{expenseId}")
    @Operation(summary = "Оновлення витрати (FR-05). Обов’язкове expectedVersion (CF-02)")
    public ExpenseDto update(@PathVariable UUID expenseId, @Valid @RequestBody UpdateExpenseRequest req) {
        return service.update(CurrentUser.id(), expenseId, req);
    }

    @DeleteMapping("/{expenseId}")
    @Operation(summary = "Видалення витрати (FR-05)")
    public ResponseEntity<Void> delete(@PathVariable UUID expenseId,
                                       @RequestParam(required = false) Long expectedVersion) {
        service.delete(CurrentUser.id(), expenseId, expectedVersion);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{expenseId}/classify")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Фонова ML-класифікація витрати (CF-05): повертає 202 і jobId")
    public ClassificationJobService.JobDto classify(@PathVariable UUID expenseId) {
        return service.classify(CurrentUser.id(), expenseId);
    }
}
