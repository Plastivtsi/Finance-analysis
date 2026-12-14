package com.spendwise.group;

import com.spendwise.category.CategoryService.CategoryRef;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class GroupDtos {

    private GroupDtos() {}

    public record CreateGroupRequest(
            @NotBlank(message = "Вкажіть назву групи") @Size(max = 100, message = "Назва не довша 100 символів") String name,
            @Size(max = 500, message = "Опис не довший 500 символів") String description,
            @Pattern(regexp = "TRIP|EVENT|HOUSEHOLD|OTHER", message = "Тип: TRIP, EVENT, HOUSEHOLD або OTHER") String kind,
            @NotBlank(message = "Вкажіть базову валюту") @Size(min = 3, max = 3, message = "Код валюти має містити 3 літери")
            String baseCurrency) {}

    public record UpdateGroupRequest(
            @Size(min = 1, max = 100, message = "Назва має містити від 1 до 100 символів") String name,
            @Size(max = 500, message = "Опис не довший 500 символів") String description,
            @Pattern(regexp = "TRIP|EVENT|HOUSEHOLD|OTHER", message = "Тип: TRIP, EVENT, HOUSEHOLD або OTHER") String kind) {}

    public record MemberDto(UUID userId, String displayName, String email, String role, String status,
                            Instant joinedAt, BigDecimal paid, BigDecimal share, BigDecimal balance) {}

    public record GroupSummaryDto(UUID id, String name, String description, String kind, String baseCurrency,
                                  String status, String myRole, long memberCount, BigDecimal myBalance,
                                  BigDecimal totalSpent, long expenseCount, long pendingForMe, Instant createdAt,
                                  Instant closedAt, List<String> memberNames) {}

    public record GroupDetailDto(GroupSummaryDto group, List<MemberDto> members, boolean canManage,
                                 String closedByName) {}

    public record InviteRequest(
            @NotBlank(message = "Вкажіть email") @Email(message = "Некоректна адреса електронної пошти") String email) {}

    public record InvitationDto(UUID id, UUID groupId, String groupName, String email, String status,
                                String invitedByName, boolean registeredUser, Instant createdAt, Instant expiresAt,
                                String inviteUrl) {}

    public record InvitationPreview(String groupName, String groupKind, String baseCurrency, String invitedByName,
                                    long memberCount, String email, String status, boolean expired) {}

    public record TokenRequest(@NotBlank(message = "Вкажіть токен запрошення") String token) {}

    public record ParticipantRequest(
            @NotNull(message = "Вкажіть учасника") UUID userId,
            @PositiveOrZero(message = "Сума частки не може бути від’ємною") BigDecimal amount,
            @Positive(message = "Відсоток має бути більшим за 0") BigDecimal percent,
            @Positive(message = "Кількість часток має бути більшою за 0") Integer weight) {}

    public record GroupExpenseRequest(
            @NotBlank(message = "Вкажіть опис") @Size(max = 500, message = "Опис не довший 500 символів") String description,
            @NotNull(message = "Вкажіть суму") @Positive(message = "Сума має бути більшою за 0")
            @Digits(integer = 12, fraction = 2, message = "Не більше двох знаків після коми") BigDecimal amount,
            @NotNull(message = "Вкажіть дату") LocalDate date,
            UUID categoryId,
            @NotNull(message = "Вкажіть платника") UUID payerId,
            @NotNull(message = "Вкажіть тип розподілу") @Pattern(regexp = "EQUAL|EXACT|PERCENT|SHARES",
                    message = "Тип розподілу: EQUAL, EXACT, PERCENT або SHARES") String splitType,
            @NotEmpty(message = "Оберіть учасників") @Size(max = 100) List<@Valid ParticipantRequest> participants,
            Long expectedVersion) {}

    public record ShareDto(UUID userId, String displayName, BigDecimal amount, BigDecimal percent, Integer weight) {}

    public record GroupExpenseDto(UUID id, UUID groupId, String description, BigDecimal amount, String currency,
                                  LocalDate date, UUID categoryId, CategoryRef category, UUID payerId, String payerName,
                                  String splitType, List<ShareDto> shares, BigDecimal myShare, UUID createdBy,
                                  String createdByName, boolean canEdit, long version, Instant createdAt,
                                  Instant updatedAt) {}

    public record BalanceDto(UUID userId, String displayName, String status, BigDecimal paid, BigDecimal share,
                             BigDecimal sent, BigDecimal received, BigDecimal balance) {}

    public record TransferDto(UUID fromUserId, String fromName, UUID toUserId, String toName, BigDecimal amount,
                              String currency, UUID pendingSettlementId) {}

    public record SettlementRequest(
            @NotNull(message = "Вкажіть боржника") UUID debtorId,
            @NotNull(message = "Вкажіть отримувача") UUID creditorId,
            @NotNull(message = "Вкажіть суму") @Positive(message = "Сума має бути більшою за 0")
            @Digits(integer = 12, fraction = 2, message = "Не більше двох знаків після коми") BigDecimal amount,
            @Size(max = 300, message = "Коментар не довший 300 символів") String note) {}

    public record SettlementDto(UUID id, UUID groupId, UUID debtorId, String debtorName, UUID creditorId,
                                String creditorName, BigDecimal amount, String currency, String status, String note,
                                UUID createdBy, Instant createdAt, Instant resolvedAt, String resolvedByName,
                                boolean canConfirm, boolean canCancel) {}

    public record NamedAmount(UUID id, String name, String color, String icon, BigDecimal amount, long count,
                              double percentage) {}

    public record MemberStat(UUID userId, String displayName, BigDecimal paid, BigDecimal share) {}

    public record PeriodAmount(String period, BigDecimal amount) {}

    public record GroupStatsDto(String currency, BigDecimal totalSpent, long expenseCount, BigDecimal averageExpense,
                                List<NamedAmount> byCategory, List<MemberStat> byMember, List<PeriodAmount> timeline,
                                LocalDate firstDate, LocalDate lastDate) {}

    public record AuditDto(UUID id, String action, String entityType, UUID entityId, String summary,
                           UUID actorId, String actorName, Instant createdAt, String details) {}

    public record GroupReportDto(GroupSummaryDto group, List<BalanceDto> balances, List<TransferDto> transfers,
                                 List<SettlementDto> settlements, boolean allSettled, BigDecimal outstanding,
                                 GroupStatsDto stats) {}
}
