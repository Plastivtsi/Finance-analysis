package com.spendwise.export;

import com.spendwise.analytics.AnalyticsService;
import com.spendwise.category.Category;
import com.spendwise.category.CategoryService;
import com.spendwise.common.ApiException;
import com.spendwise.expense.Expense;
import com.spendwise.expense.ExpenseRepository;
import com.spendwise.group.GroupDtos.*;
import com.spendwise.group.GroupExpenseService;
import com.spendwise.group.GroupStatsService;
import com.spendwise.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Експорт у CSV (UTF-8 з BOM, роздільник «;» — коректно відкривається в Excel з українською локаллю).
 * Значення, що починаються з = + - @, екрануються апострофом (захист від CSV-injection).
 */
@RestController
@RequestMapping("/api/export")
@Tag(name = "Export", description = "Експорт витрат, звітів та аналітики у CSV")
public class ExportController {

    private static final MediaType CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final ExpenseRepository expenses;
    private final CategoryService categoryService;
    private final GroupExpenseService groupExpenses;
    private final GroupStatsService groupStats;
    private final AnalyticsService analytics;

    public ExportController(ExpenseRepository expenses, CategoryService categoryService,
                            GroupExpenseService groupExpenses, GroupStatsService groupStats, AnalyticsService analytics) {
        this.expenses = expenses;
        this.categoryService = categoryService;
        this.groupExpenses = groupExpenses;
        this.groupStats = groupStats;
        this.analytics = analytics;
    }

    @GetMapping("/expenses.csv")
    @Operation(summary = "Особисті витрати за період у CSV")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResponseEntity<byte[]> personal(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo) {
        UUID userId = CurrentUser.id();
        LocalDate from = dateFrom != null ? dateFrom : LocalDate.of(2000, 1, 1);
        LocalDate to = dateTo != null ? dateTo : LocalDate.now().plusDays(1);
        if (from.isAfter(to)) throw ApiException.fieldError("dateFrom", "Дата початку має бути не пізніше дати завершення.");
        Map<UUID, Category> cats = categoryService.visibleMap(userId);
        Csv csv = new Csv("Дата", "Опис", "Сума", "Валюта", "Категорія", "Створено");
        for (Expense e : expenses.personalRange(userId, from, to)) {
            Category c = e.getCategoryId() == null ? null : cats.get(e.getCategoryId());
            csv.row(e.getExpenseDate(), e.getDescription(), e.getAmount().toPlainString(), e.getCurrency(),
                    c == null ? "Без категорії" : c.getName(), e.getCreatedAt());
        }
        return csv.response("spendwise-expenses-" + from + "_" + to + ".csv");
    }

    @GetMapping("/groups/{groupId}/expenses.csv")
    @Operation(summary = "Витрати групи з частками учасників у CSV")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResponseEntity<byte[]> groupExpenses(@PathVariable UUID groupId) {
        List<GroupExpenseDto> list = groupExpenses.list(CurrentUser.id(), groupId);
        Csv csv = new Csv("Дата", "Опис", "Сума", "Валюта", "Категорія", "Платник", "Тип розподілу", "Частки");
        for (GroupExpenseDto e : list) {
            String shares = e.shares().stream().map(s -> s.displayName() + ": " + s.amount().toPlainString())
                    .collect(Collectors.joining(" | "));
            csv.row(e.date(), e.description(), e.amount().toPlainString(), e.currency(),
                    e.category() == null ? "Без категорії" : e.category().name(), e.payerName(), e.splitType(), shares);
        }
        return csv.response("group-" + groupId + "-expenses.csv");
    }

    @GetMapping("/groups/{groupId}/report.csv")
    @Operation(summary = "Підсумковий звіт групи (баланси, перекази, погашення) у CSV")
    public ResponseEntity<byte[]> groupReport(@PathVariable UUID groupId) {
        GroupReportDto r = groupStats.report(CurrentUser.id(), groupId);
        Csv csv = new Csv("Розділ", "Учасник / Опис", "Показник 1", "Показник 2", "Показник 3", "Показник 4", "Значення");
        GroupSummaryDto g = r.group();
        csv.row("Група", g.name(), "Валюта: " + g.baseCurrency(), "Статус: " + g.status(),
                "Учасників: " + g.memberCount(), "Витрат: " + r.stats().expenseCount(), r.stats().totalSpent().toPlainString());
        csv.row("", "", "", "", "", "", "");
        csv.row("Баланси", "Учасник", "Сплатив", "Частка", "Надіслав", "Отримав", "Баланс");
        for (BalanceDto b : r.balances()) {
            csv.row("Баланс", b.displayName(), b.paid().toPlainString(), b.share().toPlainString(),
                    b.sent().toPlainString(), b.received().toPlainString(), b.balance().toPlainString());
        }
        csv.row("", "", "", "", "", "", "");
        csv.row("Рекомендовані перекази", "Від", "Кому", "", "", "", "Сума");
        for (TransferDto t : r.transfers()) {
            csv.row("Переказ", t.fromName(), t.toName(), "", "", "", t.amount().toPlainString());
        }
        if (r.transfers().isEmpty()) csv.row("Переказ", "Усі борги погашено", "", "", "", "", "0.00");
        csv.row("", "", "", "", "", "", "");
        csv.row("Погашення", "Боржник", "Отримувач", "Статус", "Створено", "Підтверджено", "Сума");
        for (SettlementDto s : r.settlements()) {
            csv.row("Погашення", s.debtorName(), s.creditorName(), s.status(), s.createdAt(),
                    s.resolvedAt() == null ? "" : s.resolvedAt(), s.amount().toPlainString());
        }
        csv.row("", "", "", "", "", "", "");
        csv.row("Категорії", "Категорія", "Кількість", "Частка, %", "", "", "Сума");
        for (NamedAmount c : r.stats().byCategory()) {
            csv.row("Категорія", c.name(), c.count(), c.percentage(), "", "", c.amount().toPlainString());
        }
        return csv.response("group-" + groupId + "-report.csv");
    }

    @GetMapping("/analytics.csv")
    @Operation(summary = "Аналітика за період (категорії та динаміка) у CSV")
    public ResponseEntity<byte[]> analytics(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(required = false) String currency) {
        AnalyticsService.Dashboard d = analytics.dashboard(CurrentUser.id(), dateFrom, dateTo, currency, null);
        AnalyticsService.Summary s = d.summary();
        Csv csv = new Csv("Розділ", "Назва", "Поточний період", "Попередній період", "Зміна, %");
        csv.row("Період", s.period().dateFrom() + " — " + s.period().dateTo(), s.totalAmount().toPlainString(),
                s.previousPeriodTotal().toPlainString(), s.changePercent() == null ? "" : s.changePercent());
        csv.row("Валюта", s.currency(), "", "", "");
        csv.row("Особисті", "", s.personalAmount().toPlainString(), "", "");
        csv.row("Частки в групах", "", s.groupShareAmount().toPlainString(), "", "");
        csv.row("Середнє за день", "", s.averagePerDay().toPlainString(), "", "");
        for (AnalyticsService.CompareRow r : d.comparison()) {
            csv.row("Категорія", r.categoryName(), r.current().toPlainString(), r.previous().toPlainString(),
                    r.changePercent() == null ? "" : r.changePercent());
        }
        for (AnalyticsService.TimelinePoint p : d.timeline()) {
            csv.row("Динаміка (" + d.granularity() + ")", p.period(), p.amount().toPlainString(), "", "");
        }
        return csv.response("spendwise-analytics-" + s.period().dateFrom() + "_" + s.period().dateTo() + ".csv");
    }

    /** Мінімальний RFC 4180-сумісний CSV-писач. */
    static final class Csv {
        private final StringBuilder sb = new StringBuilder("﻿");

        Csv(String... header) {
            row((Object[]) header);
        }

        Csv row(Object... values) {
            for (int i = 0; i < values.length; i++) {
                if (i > 0) sb.append(';');
                sb.append(escape(values[i] == null ? "" : String.valueOf(values[i])));
            }
            sb.append("\r\n");
            return this;
        }

        static String escape(String v) {
            String s = v;
            if (!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0 && !isNumber(s)) s = "'" + s;
            if (s.contains(";") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
                s = "\"" + s.replace("\"", "\"\"") + "\"";
            }
            return s;
        }

        private static boolean isNumber(String s) {
            return s.matches("-?\\d+(\\.\\d+)?");
        }

        ResponseEntity<byte[]> response(String filename) {
            return ResponseEntity.ok()
                    .contentType(CSV)
                    .header(HttpHeaders.CONTENT_DISPOSITION,
                            ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
                    .header(HttpHeaders.CACHE_CONTROL, "no-store")
                    .body(sb.toString().getBytes(StandardCharsets.UTF_8));
        }
    }
}
