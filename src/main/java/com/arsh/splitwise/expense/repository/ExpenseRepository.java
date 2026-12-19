package com.arsh.splitwise.expense.repository;

import com.arsh.splitwise.expense.entity.Expense;
import com.arsh.splitwise.groups.entity.Group;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ExpenseRepository extends JpaRepository<Expense, Long> {

    Optional<Expense> findByIdAndDeletedFalse(Long id);

    List<Expense> findByGroupAndDeletedFalseOrderByCreatedAtDesc(Group group);
}