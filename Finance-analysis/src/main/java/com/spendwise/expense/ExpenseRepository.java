package com.spendwise.expense;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ExpenseRepository extends JpaRepository<Expense, UUID>, JpaSpecificationExecutor<Expense> {

    @Query("select e from Expense e where e.id = :id and e.ownerId = :ownerId and e.groupId is null")
    Optional<Expense> findPersonal(@Param("id") UUID id, @Param("ownerId") UUID ownerId);

    @Query("select new com.spendwise.expense.LedgerRow(e.id, e.expenseDate, e.amount, e.categoryId, "
            + "e.description, e.groupId, e.amount) from Expense e "
            + "where e.ownerId = :userId and e.groupId is null and e.currency = :currency "
            + "and e.expenseDate >= :from and e.expenseDate <= :to")
    List<LedgerRow> personalLedger(@Param("userId") UUID userId, @Param("currency") String currency,
                                   @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("select new com.spendwise.expense.LedgerRow(e.id, e.expenseDate, s.amount, e.categoryId, "
            + "e.description, e.groupId, e.amount) from ExpenseShare s join s.expense e "
            + "where s.userId = :userId and e.groupId is not null and e.currency = :currency "
            + "and e.expenseDate >= :from and e.expenseDate <= :to")
    List<LedgerRow> groupShareLedger(@Param("userId") UUID userId, @Param("currency") String currency,
                                     @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("select distinct e.currency from Expense e where e.ownerId = :userId and e.groupId is null")
    List<String> personalCurrencies(@Param("userId") UUID userId);

    @Query("select distinct e.currency from ExpenseShare s join s.expense e where s.userId = :userId")
    List<String> shareCurrencies(@Param("userId") UUID userId);

    @Query("select count(e) from Expense e where e.categoryId = :categoryId")
    long countByCategory(@Param("categoryId") UUID categoryId);

    @Query("select e.categoryId, count(e) from Expense e where e.ownerId = :userId and e.categoryId is not null "
            + "group by e.categoryId")
    List<Object[]> usageByCategory(@Param("userId") UUID userId);

    @Modifying
    @Query("update Expense e set e.categoryId = :to, e.version = e.version + 1 where e.categoryId = :from")
    int reassignCategory(@Param("from") UUID from, @Param("to") UUID to);

    @Modifying
    @Query("update Expense e set e.categoryId = null, e.version = e.version + 1 where e.categoryId = :from")
    int clearCategory(@Param("from") UUID from);

    @Query("select e from Expense e where e.groupId = :groupId order by e.expenseDate desc, e.createdAt desc")
    List<Expense> findByGroup(@Param("groupId") UUID groupId);

    @Query("select e from Expense e where e.id = :id and e.groupId = :groupId")
    Optional<Expense> findInGroup(@Param("id") UUID id, @Param("groupId") UUID groupId);

    @Query("select e from Expense e where e.ownerId = :userId and e.groupId is null and e.categoryId is null")
    List<Expense> findUncategorizedPersonal(@Param("userId") UUID userId);

    @Query("select e from Expense e where e.ownerId = :userId and e.groupId is null "
            + "and e.expenseDate >= :from and e.expenseDate <= :to order by e.expenseDate desc, e.createdAt desc")
    List<Expense> personalRange(@Param("userId") UUID userId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("select count(e) from Expense e where e.groupId is null")
    long countPersonal();

    @Query("select count(e) from Expense e where e.groupId is not null")
    long countGroup();

    @Modifying
    @Query("delete from Expense e where e.ownerId = :userId and e.groupId is null")
    int deleteAllPersonal(@Param("userId") UUID userId);
}
