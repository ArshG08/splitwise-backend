package com.arsh.splitwise.expense.entity;

import com.arsh.splitwise.common.audit.BaseEntity;
import com.arsh.splitwise.expense.enums.ExpenseCategory;
import com.arsh.splitwise.expense.enums.ExpenseSplitType;
import com.arsh.splitwise.groups.entity.Group;
import com.arsh.splitwise.user.entity.User;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.ColumnDefault;

import java.math.BigDecimal;

@Entity
@Table(name = "expenses")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Expense extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "group_id", nullable = false)
    private Group group;

    @Column(nullable = false)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @ColumnDefault("'OTHER'")
    private ExpenseCategory category;

    @Column(name = "total_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal totalAmount;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payer_id", nullable = false)
    private User payer;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by_id", nullable = false)
    private User createdBy;

    @Enumerated(EnumType.STRING)
    @Column(name = "split_type", nullable = false)
    private ExpenseSplitType splitType;

    @Column(nullable = false)
    @ColumnDefault("false")
    private boolean deleted;
}
