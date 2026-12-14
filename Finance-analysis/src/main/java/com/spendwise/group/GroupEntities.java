package com.spendwise.group;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Сутності групового обліку: група, учасник, запрошення, погашення (settlement), запис журналу. */
public final class GroupEntities {

    private GroupEntities() {}

    @Entity(name = "ExpenseGroup")
    @Table(name = "expense_groups")
    public static class ExpenseGroup {
        public static final String ACTIVE = "ACTIVE";
        public static final String CLOSED = "CLOSED";

        @Id
        @GeneratedValue(strategy = GenerationType.UUID)
        private UUID id;
        @Column(nullable = false, length = 100)
        private String name;
        @Column(length = 500)
        private String description;
        @Column(nullable = false, length = 20)
        private String kind = "TRIP";
        @Column(name = "base_currency", nullable = false, length = 3)
        private String baseCurrency;
        @Column(nullable = false, length = 20)
        private String status = ACTIVE;
        @Column(name = "created_by", nullable = false)
        private UUID createdBy;
        @Column(name = "created_at", nullable = false)
        private Instant createdAt = Instant.now();
        @Column(name = "closed_at")
        private Instant closedAt;
        @Column(name = "closed_by")
        private UUID closedBy;
        @Version
        private Long version;

        public boolean isActive() { return ACTIVE.equals(status); }

        public UUID getId() { return id; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }
        public String getKind() { return kind; }
        public void setKind(String kind) { this.kind = kind; }
        public String getBaseCurrency() { return baseCurrency; }
        public void setBaseCurrency(String baseCurrency) { this.baseCurrency = baseCurrency; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public UUID getCreatedBy() { return createdBy; }
        public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
        public Instant getCreatedAt() { return createdAt; }
        public Instant getClosedAt() { return closedAt; }
        public void setClosedAt(Instant closedAt) { this.closedAt = closedAt; }
        public UUID getClosedBy() { return closedBy; }
        public void setClosedBy(UUID closedBy) { this.closedBy = closedBy; }
        public Long getVersion() { return version; }
    }

    @Entity(name = "GroupMember")
    @Table(name = "group_members")
    public static class GroupMember {
        public static final String ADMIN = "ADMIN";
        public static final String MEMBER = "MEMBER";
        public static final String ACTIVE = "ACTIVE";
        public static final String LEFT = "LEFT";

        @Id
        @GeneratedValue(strategy = GenerationType.UUID)
        private UUID id;
        @Column(name = "group_id", nullable = false)
        private UUID groupId;
        @Column(name = "user_id", nullable = false)
        private UUID userId;
        @Column(nullable = false, length = 20)
        private String role;
        @Column(nullable = false, length = 20)
        private String status = ACTIVE;
        @Column(name = "joined_at", nullable = false)
        private Instant joinedAt = Instant.now();

        protected GroupMember() {}

        public GroupMember(UUID groupId, UUID userId, String role) {
            this.groupId = groupId;
            this.userId = userId;
            this.role = role;
        }

        public boolean isActive() { return ACTIVE.equals(status); }
        public boolean isAdmin() { return ADMIN.equals(role) && isActive(); }

        public UUID getId() { return id; }
        public UUID getGroupId() { return groupId; }
        public UUID getUserId() { return userId; }
        public String getRole() { return role; }
        public void setRole(String role) { this.role = role; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Instant getJoinedAt() { return joinedAt; }
        public void setJoinedAt(Instant joinedAt) { this.joinedAt = joinedAt; }
    }

    @Entity(name = "GroupInvitation")
    @Table(name = "group_invitations")
    public static class GroupInvitation {
        public static final String PENDING = "PENDING";
        public static final String ACCEPTED = "ACCEPTED";
        public static final String DECLINED = "DECLINED";
        public static final String REVOKED = "REVOKED";

        @Id
        @GeneratedValue(strategy = GenerationType.UUID)
        private UUID id;
        @Column(name = "group_id", nullable = false)
        private UUID groupId;
        @Column(nullable = false, length = 254)
        private String email;
        @Column(name = "invited_user_id")
        private UUID invitedUserId;
        @Column(name = "invited_by", nullable = false)
        private UUID invitedBy;
        @Column(name = "token_hash", nullable = false, length = 64)
        private String tokenHash;
        @Column(nullable = false, length = 20)
        private String status = PENDING;
        @Column(name = "created_at", nullable = false)
        private Instant createdAt = Instant.now();
        @Column(name = "expires_at", nullable = false)
        private Instant expiresAt;
        @Column(name = "responded_at")
        private Instant respondedAt;

        protected GroupInvitation() {}

        public GroupInvitation(UUID groupId, String email, UUID invitedUserId, UUID invitedBy, String tokenHash,
                               Instant expiresAt) {
            this.groupId = groupId;
            this.email = email;
            this.invitedUserId = invitedUserId;
            this.invitedBy = invitedBy;
            this.tokenHash = tokenHash;
            this.expiresAt = expiresAt;
        }

        public boolean isPending(Instant now) { return PENDING.equals(status) && expiresAt.isAfter(now); }

        public UUID getId() { return id; }
        public UUID getGroupId() { return groupId; }
        public String getEmail() { return email; }
        public UUID getInvitedUserId() { return invitedUserId; }
        public void setInvitedUserId(UUID invitedUserId) { this.invitedUserId = invitedUserId; }
        public UUID getInvitedBy() { return invitedBy; }
        public String getTokenHash() { return tokenHash; }
        public void setTokenHash(String tokenHash) { this.tokenHash = tokenHash; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Instant getCreatedAt() { return createdAt; }
        public Instant getExpiresAt() { return expiresAt; }
        public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
        public Instant getRespondedAt() { return respondedAt; }
        public void setRespondedAt(Instant respondedAt) { this.respondedAt = respondedAt; }
    }

    @Entity(name = "Settlement")
    @Table(name = "settlements")
    public static class Settlement {
        public static final String PENDING = "PENDING";
        public static final String CONFIRMED = "CONFIRMED";
        public static final String REJECTED = "REJECTED";
        public static final String CANCELLED = "CANCELLED";

        @Id
        @GeneratedValue(strategy = GenerationType.UUID)
        private UUID id;
        @Column(name = "group_id", nullable = false)
        private UUID groupId;
        @Column(name = "debtor_id", nullable = false)
        private UUID debtorId;
        @Column(name = "creditor_id", nullable = false)
        private UUID creditorId;
        @Column(nullable = false, precision = 14, scale = 2)
        private BigDecimal amount;
        @Column(nullable = false, length = 3)
        private String currency;
        @Column(nullable = false, length = 20)
        private String status = PENDING;
        @Column(length = 300)
        private String note;
        @Column(name = "created_by", nullable = false)
        private UUID createdBy;
        @Column(name = "created_at", nullable = false)
        private Instant createdAt = Instant.now();
        @Column(name = "resolved_at")
        private Instant resolvedAt;
        @Column(name = "resolved_by")
        private UUID resolvedBy;
        @Version
        private Long version;

        public UUID getId() { return id; }
        public UUID getGroupId() { return groupId; }
        public void setGroupId(UUID groupId) { this.groupId = groupId; }
        public UUID getDebtorId() { return debtorId; }
        public void setDebtorId(UUID debtorId) { this.debtorId = debtorId; }
        public UUID getCreditorId() { return creditorId; }
        public void setCreditorId(UUID creditorId) { this.creditorId = creditorId; }
        public BigDecimal getAmount() { return amount; }
        public void setAmount(BigDecimal amount) { this.amount = amount; }
        public String getCurrency() { return currency; }
        public void setCurrency(String currency) { this.currency = currency; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public String getNote() { return note; }
        public void setNote(String note) { this.note = note; }
        public UUID getCreatedBy() { return createdBy; }
        public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
        public Instant getCreatedAt() { return createdAt; }
        public Instant getResolvedAt() { return resolvedAt; }
        public void setResolvedAt(Instant resolvedAt) { this.resolvedAt = resolvedAt; }
        public UUID getResolvedBy() { return resolvedBy; }
        public void setResolvedBy(UUID resolvedBy) { this.resolvedBy = resolvedBy; }
        public Long getVersion() { return version; }
    }

    @Entity(name = "AuditEntry")
    @Table(name = "group_audit_log")
    public static class AuditEntry {
        @Id
        @GeneratedValue(strategy = GenerationType.UUID)
        private UUID id;
        @Column(name = "group_id", nullable = false)
        private UUID groupId;
        @Column(name = "actor_id")
        private UUID actorId;
        @Column(nullable = false, length = 40)
        private String action;
        @Column(name = "entity_type", length = 30)
        private String entityType;
        @Column(name = "entity_id")
        private UUID entityId;
        @Column(nullable = false, length = 500)
        private String summary;
        @Column(length = 10000)
        private String details;
        @Column(name = "dedup_key", length = 120)
        private String dedupKey;
        @Column(name = "created_at", nullable = false)
        private Instant createdAt = Instant.now();

        protected AuditEntry() {}

        public AuditEntry(UUID groupId, UUID actorId, String action, String entityType, UUID entityId, String summary,
                          String details, String dedupKey) {
            this.groupId = groupId;
            this.actorId = actorId;
            this.action = action;
            this.entityType = entityType;
            this.entityId = entityId;
            this.summary = summary.length() > 500 ? summary.substring(0, 497) + "…" : summary;
            this.details = details;
            this.dedupKey = dedupKey;
        }

        public UUID getId() { return id; }
        public UUID getGroupId() { return groupId; }
        public UUID getActorId() { return actorId; }
        public String getAction() { return action; }
        public String getEntityType() { return entityType; }
        public UUID getEntityId() { return entityId; }
        public String getSummary() { return summary; }
        public String getDetails() { return details; }
        public Instant getCreatedAt() { return createdAt; }
    }
}
