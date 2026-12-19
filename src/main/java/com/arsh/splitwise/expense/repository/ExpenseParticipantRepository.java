package com.arsh.splitwise.expense.repository;

import com.arsh.splitwise.expense.entity.Expense;
import com.arsh.splitwise.expense.entity.ExpenseParticipant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ExpenseParticipantRepository extends JpaRepository<ExpenseParticipant, Long> {

    List<ExpenseParticipant> findByExpense(Expense expense);

    List<ExpenseParticipant> findByExpenseIn(List<Expense> expenses);

    @Modifying
    @Query("delete from ExpenseParticipant p where p.expense = :expense")
    void deleteByExpense(@Param("expense") Expense expense);
}
