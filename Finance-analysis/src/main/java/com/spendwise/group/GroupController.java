package com.spendwise.group;

import com.spendwise.group.GroupDtos.*;
import com.spendwise.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@Tag(name = "Groups", description = "Групи, учасники, групові витрати, баланси та погашення (FR-10 – FR-22)")
public class GroupController {

    private final GroupService groups;
    private final GroupExpenseService groupExpenses;
    private final SettlementService settlements;
    private final GroupStatsService stats;

    public GroupController(GroupService groups, GroupExpenseService groupExpenses, SettlementService settlements,
                           GroupStatsService stats) {
        this.groups = groups;
        this.groupExpenses = groupExpenses;
        this.settlements = settlements;
        this.stats = stats;
    }

    // ---- групи

    @GetMapping("/api/groups")
    @Operation(summary = "Мої групи")
    public List<GroupSummaryDto> list() {
        return groups.listForUser(CurrentUser.id());
    }

    @PostMapping("/api/groups")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Створити групу (FR-10). Творець стає адміністратором")
    public GroupDetailDto create(@Valid @RequestBody CreateGroupRequest req) {
        return groups.create(CurrentUser.id(), req);
    }

    @GetMapping("/api/groups/{groupId}")
    @Operation(summary = "Деталі групи з учасниками та балансами")
    public GroupDetailDto detail(@PathVariable UUID groupId) {
        return groups.detail(CurrentUser.id(), groupId);
    }

    @PutMapping("/api/groups/{groupId}")
    @Operation(summary = "Оновити назву/опис групи (адміністратор)")
    public GroupDetailDto update(@PathVariable UUID groupId, @Valid @RequestBody UpdateGroupRequest req) {
        return groups.update(CurrentUser.id(), groupId, req);
    }

    @PostMapping("/api/groups/{groupId}/close")
    @Operation(summary = "Завершити групу (FR-21): нові витрати блокуються, борги зберігаються")
    public GroupDetailDto close(@PathVariable UUID groupId) {
        return groups.close(CurrentUser.id(), groupId);
    }

    // ---- учасники

    @DeleteMapping("/api/groups/{groupId}/members/{userId}")
    @Operation(summary = "Видалити учасника (адміністратор) або вийти з групи (сам учасник)")
    public ResponseEntity<Void> removeMember(@PathVariable UUID groupId, @PathVariable UUID userId) {
        groups.removeMember(CurrentUser.id(), groupId, userId);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/api/groups/{groupId}/members/{userId}/role")
    @Operation(summary = "Змінити роль учасника (ADMIN / MEMBER)")
    public GroupDetailDto changeRole(@PathVariable UUID groupId, @PathVariable UUID userId,
                                     @RequestBody Map<String, String> body) {
        groups.changeRole(CurrentUser.id(), groupId, userId, body.get("role"));
        return groups.detail(CurrentUser.id(), groupId);
    }

    // ---- запрошення

    @PostMapping("/api/groups/{groupId}/invitations")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Запросити учасника за email (FR-11, адміністратор)")
    public InvitationDto invite(@PathVariable UUID groupId, @Valid @RequestBody InviteRequest req) {
        return groups.invite(CurrentUser.id(), groupId, req.email());
    }

    @GetMapping("/api/groups/{groupId}/invitations")
    @Operation(summary = "Запрошення групи (адміністратор)")
    public List<InvitationDto> groupInvitations(@PathVariable UUID groupId) {
        return groups.groupInvitations(CurrentUser.id(), groupId);
    }

    @DeleteMapping("/api/groups/{groupId}/invitations/{invitationId}")
    @Operation(summary = "Скасувати запрошення")
    public ResponseEntity<Void> revoke(@PathVariable UUID groupId, @PathVariable UUID invitationId) {
        groups.revoke(CurrentUser.id(), groupId, invitationId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/invitations")
    @Operation(summary = "Мої активні запрошення")
    public List<InvitationDto> myInvitations() {
        return groups.myInvitations(CurrentUser.id());
    }

    @GetMapping("/api/invitations/preview/{token}")
    @SecurityRequirements
    @Operation(summary = "Публічний перегляд запрошення за токеном з листа")
    public InvitationPreview preview(@PathVariable String token) {
        return groups.preview(token);
    }

    @PostMapping("/api/invitations/accept")
    @Operation(summary = "Прийняти запрошення за токеном з листа")
    public GroupDetailDto acceptByToken(@Valid @RequestBody TokenRequest req) {
        return groups.acceptByToken(CurrentUser.id(), req.token());
    }

    @PostMapping("/api/invitations/{invitationId}/accept")
    @Operation(summary = "Прийняти запрошення")
    public GroupDetailDto accept(@PathVariable UUID invitationId) {
        return groups.acceptById(CurrentUser.id(), invitationId);
    }

    @PostMapping("/api/invitations/{invitationId}/decline")
    @Operation(summary = "Відхилити запрошення")
    public ResponseEntity<Void> decline(@PathVariable UUID invitationId) {
        groups.decline(CurrentUser.id(), invitationId);
        return ResponseEntity.noContent().build();
    }

    // ---- групові витрати

    @GetMapping("/api/groups/{groupId}/expenses")
    @Operation(summary = "Історія витрат групи (FR-17)")
    public List<GroupExpenseDto> expenses(@PathVariable UUID groupId) {
        return groupExpenses.list(CurrentUser.id(), groupId);
    }

    @PostMapping("/api/groups/{groupId}/expenses")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Додати групову витрату (FR-12, FR-13)")
    public GroupExpenseDto createExpense(@PathVariable UUID groupId, @Valid @RequestBody GroupExpenseRequest req) {
        return groupExpenses.create(CurrentUser.id(), groupId, req);
    }

    @GetMapping("/api/groups/{groupId}/expenses/{expenseId}")
    @Operation(summary = "Деталі групової витрати")
    public GroupExpenseDto getExpense(@PathVariable UUID groupId, @PathVariable UUID expenseId) {
        return groupExpenses.get(CurrentUser.id(), groupId, expenseId);
    }

    @PutMapping("/api/groups/{groupId}/expenses/{expenseId}")
    @Operation(summary = "Змінити групову витрату (автор або адміністратор; expectedVersion обов’язковий)")
    public GroupExpenseDto updateExpense(@PathVariable UUID groupId, @PathVariable UUID expenseId,
                                         @Valid @RequestBody GroupExpenseRequest req) {
        return groupExpenses.update(CurrentUser.id(), groupId, expenseId, req);
    }

    @DeleteMapping("/api/groups/{groupId}/expenses/{expenseId}")
    @Operation(summary = "Видалити групову витрату")
    public ResponseEntity<Void> deleteExpense(@PathVariable UUID groupId, @PathVariable UUID expenseId,
                                              @RequestParam(required = false) Long expectedVersion) {
        groupExpenses.delete(CurrentUser.id(), groupId, expenseId, expectedVersion);
        return ResponseEntity.noContent().build();
    }

    // ---- баланси та погашення

    @GetMapping("/api/groups/{groupId}/balances")
    @Operation(summary = "Баланси учасників (FR-14)")
    public List<BalanceDto> balances(@PathVariable UUID groupId) {
        return settlements.balances(CurrentUser.id(), groupId);
    }

    @GetMapping("/api/groups/{groupId}/settlements/suggested")
    @Operation(summary = "Рекомендовані перекази для погашення боргів (FR-15)")
    public List<TransferDto> suggested(@PathVariable UUID groupId) {
        return settlements.suggested(CurrentUser.id(), groupId);
    }

    @GetMapping("/api/groups/{groupId}/settlements")
    @Operation(summary = "Історія погашень")
    public List<SettlementDto> settlements(@PathVariable UUID groupId) {
        return settlements.list(CurrentUser.id(), groupId);
    }

    @PostMapping("/api/groups/{groupId}/settlements")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Зафіксувати погашення: від боржника — PENDING, від отримувача — одразу CONFIRMED")
    public SettlementDto createSettlement(@PathVariable UUID groupId, @Valid @RequestBody SettlementRequest req) {
        return settlements.create(CurrentUser.id(), groupId, req);
    }

    @PostMapping("/api/groups/{groupId}/settlements/{settlementId}/confirm")
    @Operation(summary = "Підтвердити отримання (FR-16, CF-03) — лише отримувач, ідемпотентно")
    public SettlementDto confirm(@PathVariable UUID groupId, @PathVariable UUID settlementId) {
        return settlements.confirm(CurrentUser.id(), groupId, settlementId);
    }

    @PostMapping("/api/groups/{groupId}/settlements/{settlementId}/reject")
    @Operation(summary = "Відхилити погашення (отримувач)")
    public SettlementDto reject(@PathVariable UUID groupId, @PathVariable UUID settlementId) {
        return settlements.reject(CurrentUser.id(), groupId, settlementId);
    }

    @PostMapping("/api/groups/{groupId}/settlements/{settlementId}/cancel")
    @Operation(summary = "Скасувати погашення (боржник)")
    public SettlementDto cancel(@PathVariable UUID groupId, @PathVariable UUID settlementId) {
        return settlements.cancel(CurrentUser.id(), groupId, settlementId);
    }

    // ---- статистика, журнал, звіт

    @GetMapping("/api/groups/{groupId}/stats")
    @Operation(summary = "Групова статистика (FR-17)")
    public GroupStatsDto stats(@PathVariable UUID groupId) {
        return stats.stats(CurrentUser.id(), groupId);
    }

    @GetMapping("/api/groups/{groupId}/audit")
    @Operation(summary = "Журнал змін групи (FR-22)")
    public List<AuditDto> audit(@PathVariable UUID groupId) {
        return stats.audit(CurrentUser.id(), groupId);
    }

    @GetMapping("/api/groups/{groupId}/report")
    @Operation(summary = "Підсумковий звіт групи")
    public GroupReportDto report(@PathVariable UUID groupId) {
        return stats.report(CurrentUser.id(), groupId);
    }
}
