package com.spendwise.analytics;

import com.spendwise.analytics.AnalyticsService.*;
import com.spendwise.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/analytics")
@Tag(name = "Analytics", description = "Аналітика витрат за періодами та категоріями (FR-08, FR-18)")
public class AnalyticsController {

    private final AnalyticsService service;

    public AnalyticsController(AnalyticsService service) {
        this.service = service;
    }

    @GetMapping("/summary")
    @Operation(summary = "Загальна аналітика за період (з порівнянням з попереднім періодом)")
    public Summary summary(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
                           @RequestParam(required = false) String currency) {
        return service.summary(CurrentUser.id(), dateFrom, dateTo, currency);
    }

    @GetMapping("/by-category")
    @Operation(summary = "Розподіл витрат за категоріями")
    public List<CategoryAmount> byCategory(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(required = false) String currency) {
        return service.byCategory(CurrentUser.id(), dateFrom, dateTo, currency);
    }

    @GetMapping("/timeline")
    @Operation(summary = "Динаміка витрат у часі")
    public List<TimelinePoint> timeline(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(required = false) String currency,
            @Parameter(description = "day | week | month (за замовчуванням — авто)") @RequestParam(required = false) String granularity) {
        return service.timeline(CurrentUser.id(), dateFrom, dateTo, currency, granularity);
    }

    @GetMapping("/compare")
    @Operation(summary = "Порівняння з попереднім періодом за категоріями")
    public List<CompareRow> compare(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(required = false) String currency) {
        return service.compare(CurrentUser.id(), dateFrom, dateTo, currency);
    }

    @GetMapping("/dashboard")
    @Operation(summary = "Уся панель одним запитом в узгодженому знімку (CF-04)")
    public Dashboard dashboard(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(required = false) String currency,
            @RequestParam(required = false) String granularity) {
        return service.dashboard(CurrentUser.id(), dateFrom, dateTo, currency, granularity);
    }
}
