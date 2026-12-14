package com.spendwise.group;

import com.spendwise.group.GroupEntities.*;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class GroupRepositories {

    private GroupRepositories() {}

    public interface GroupRepository extends JpaRepository<ExpenseGroup, UUID> {
        /** Песимістичне блокування рядка групи (CF-03): серіалізує фінансові зміни в межах групи. */
        @Lock(LockModeType.PESSIMISTIC_WRITE)
        @Query("select g from ExpenseGroup g where g.id = :id")
        Optional<ExpenseGroup> findByIdForUpdate(@Param("id") UUID id);

        @Query("select g from ExpenseGroup g where g.id in (select m.groupId from GroupMember m where m.userId = :userId) "
                + "order by case when g.status = 'ACTIVE' then 0 else 1 end, g.createdAt desc")
        List<ExpenseGroup> findForUser(@Param("userId") UUID userId);

        long countByStatus(String status);
    }

    public interface GroupMemberRepository extends JpaRepository<GroupMember, UUID> {
        Optional<GroupMember> findByGroupIdAndUserId(UUID groupId, UUID userId);

        List<GroupMember> findByGroupIdOrderByJoinedAtAsc(UUID groupId);

        @Query("select m from GroupMember m where m.userId = :userId and m.status = 'ACTIVE'")
        List<GroupMember> findActiveByUser(@Param("userId") UUID userId);

        @Query("select count(m) from GroupMember m where m.groupId = :groupId and m.status = 'ACTIVE'")
        long countActive(@Param("groupId") UUID groupId);

        @Query("select count(m) from GroupMember m where m.groupId = :groupId and m.status = 'ACTIVE' and m.role = 'ADMIN'")
        long countActiveAdmins(@Param("groupId") UUID groupId);

        List<GroupMember> findByUserId(UUID userId);
    }

    public interface InvitationRepository extends JpaRepository<GroupInvitation, UUID> {
        Optional<GroupInvitation> findByTokenHash(String tokenHash);

        List<GroupInvitation> findByGroupIdOrderByCreatedAtDesc(UUID groupId);

        @Query("select i from GroupInvitation i where lower(i.email) = lower(:email) and i.status = 'PENDING' "
                + "order by i.createdAt desc")
        List<GroupInvitation> findPendingForEmail(@Param("email") String email);

        @Query("select i from GroupInvitation i where i.groupId = :groupId and lower(i.email) = lower(:email) "
                + "and i.status = 'PENDING'")
        List<GroupInvitation> findPendingForGroupAndEmail(@Param("groupId") UUID groupId, @Param("email") String email);
    }

    public interface SettlementRepository extends JpaRepository<Settlement, UUID> {
        @Query("select s from Settlement s where s.groupId = :groupId order by s.createdAt desc")
        List<Settlement> findByGroup(@Param("groupId") UUID groupId);

        @Query("select s from Settlement s where s.groupId = :groupId and s.status = 'CONFIRMED'")
        List<Settlement> findConfirmed(@Param("groupId") UUID groupId);

        @Lock(LockModeType.PESSIMISTIC_WRITE)
        @Query("select s from Settlement s where s.id = :id and s.groupId = :groupId")
        Optional<Settlement> findForUpdate(@Param("id") UUID id, @Param("groupId") UUID groupId);

        @Query("select count(s) from Settlement s where s.status = 'PENDING' and s.creditorId = :userId")
        long countPendingForCreditor(@Param("userId") UUID userId);

        @Query("select coalesce(sum(s.amount), 0) from Settlement s where s.status = 'CONFIRMED'")
        BigDecimal totalConfirmed();
    }

    public interface AuditRepository extends JpaRepository<AuditEntry, UUID> {
        @Query("select a from AuditEntry a where a.groupId = :groupId order by a.createdAt desc")
        List<AuditEntry> findByGroup(@Param("groupId") UUID groupId);

        boolean existsByDedupKey(String dedupKey);
    }
}
