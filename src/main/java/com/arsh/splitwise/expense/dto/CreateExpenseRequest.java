package com.arsh.splitwise.expense.dto;

import com.arsh.splitwise.expense.enums.ExpenseCategory;
import com.arsh.splitwise.expense.enums.ExpenseSplitType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.List;

@Getter
@Setter
public class CreateExpenseRequest {

    @NotBlank(message = "Description is required")
    private String description;

    private ExpenseCategory category;

    @NotNull(message = "Total amount is required")
    @Positive(message = "Total amount must be positive")
    @Digits(integer = 10, fraction = 2, message = "Total amount allows at most 10 integer digits and 2 decimal places")
    private BigDecimal totalAmount;

    @NotNull(message = "Payer is required")
    private Long payerId;

    @NotNull(message = "Split type is required")
    private ExpenseSplitType splitType;

    @NotEmpty(message = "At least one participant is required")
    private List<@NotNull @Valid ExpenseParticipantRequest> participants;
}
