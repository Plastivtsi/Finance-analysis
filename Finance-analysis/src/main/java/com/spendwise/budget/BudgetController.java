package com.spendwise.budget;

import com.spendwise.budget.BudgetService.BudgetStatus;
import com.spendwise.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.UUID;

@RestController
@RequestMapping("/api/budgets")
@Tag(name = "Budgets", description = "Місячний бюджет і попередження про перевищення (FR-09)")
public class BudgetController {

    public record AmountRequest(BigDecimal amount) {}

    private final BudgetService service;

    public BudgetController(BudgetService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Стан бюджету за місяць (за замовчуванням — поточний)")
    public BudgetStatus status(@RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth month) {
        return service.status(CurrentUser.id(), month == null ? YearMonth.now() : month);
    }

    @PutMapping("/total")
    @Operation(summary = "Встановити загальний місячний бюджет (amount = null — вимкнути)")
    public BudgetStatus setTotal(@RequestBody AmountRequest req) {
        service.setTotal(CurrentUser.id(), req.amount());
        return service.status(CurrentUser.id(), YearMonth.now());
    }

    @PutMapping("/categories/{categoryId}")
    @Operation(summary = "Встановити місячний бюджет для категорії")
    public BudgetStatus setCategory(@PathVariable UUID categoryId, @RequestBody AmountRequest req) {
        service.setCategory(CurrentUser.id(), categoryId, req.amount());
        return service.status(CurrentUser.id(), YearMonth.now());
    }

    @DeleteMapping("/categories/{categoryId}")
    @Operation(summary = "Прибрати бюджет категорії")
    public BudgetStatus deleteCategory(@PathVariable UUID categoryId) {
        service.deleteCategory(CurrentUser.id(), categoryId);
        return service.status(CurrentUser.id(), YearMonth.now());
    }
}
