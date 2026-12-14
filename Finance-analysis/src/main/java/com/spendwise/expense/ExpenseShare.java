package com.spendwise.expense;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.util.UUID;

/** Частка учасника у груповій витраті (Expense Share). */
@Entity
@Table(name = "expense_shares")
public class ExpenseShare {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "expense_id", nullable = false)
    private Expense expense;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    @Column(precision = 7, scale = 4)
    private BigDecimal percent;

    @Column
    private Integer weight;

    protected ExpenseShare() {}

    public ExpenseShare(Expense expense, UUID userId, BigDecimal amount, BigDecimal percent, Integer weight) {
        this.expense = expense;
        this.userId = userId;
        this.amount = amount;
        this.percent = percent;
        this.weight = weight;
    }

    public UUID getId() { return id; }
    public Expense getExpense() { return expense; }
    public UUID getUserId() { return userId; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public BigDecimal getPercent() { return percent; }
    public void setPercent(BigDecimal percent) { this.percent = percent; }
    public Integer getWeight() { return weight; }
    public void setWeight(Integer weight) { this.weight = weight; }
}
