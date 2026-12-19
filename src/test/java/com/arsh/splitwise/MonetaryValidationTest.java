package com.arsh.splitwise;

import com.arsh.splitwise.expense.dto.CreateExpenseRequest;
import com.arsh.splitwise.expense.dto.ExpenseParticipantRequest;
import com.arsh.splitwise.expense.enums.ExpenseSplitType;
import com.arsh.splitwise.settlement.dto.CreateSettlementRequest;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MonetaryValidationTest {

    private static final ValidatorFactory factory = Validation.buildDefaultValidatorFactory();
    private static final Validator validator = factory.getValidator();

    @AfterAll
    static void closeFactory() {
        factory.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"100", "12.3", "12.34", "0.01", "9999999999.99"})
    void acceptsSupportedAmounts(BigDecimal amount) {
        assertTrue(validator.validate(expense(amount, amount, ExpenseSplitType.EXACT)).isEmpty());
        assertTrue(validator.validate(settlement(amount)).isEmpty());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"0", "-0.01", "0.001", "12.345", "1.230", "10000000000"})
    void rejectsInvalidExpenseAndSettlementAmounts(BigDecimal amount) {
        assertOnlyViolation(expense(amount, null, ExpenseSplitType.EQUAL), "totalAmount");
        assertOnlyViolation(settlement(amount), "amount");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.00", "-1", "0.005", "1.230", "10000000000.00"})
    void rejectsInvalidNestedSharesWhenProvided(BigDecimal share) {
        assertOnlyViolation(expense(BigDecimal.TEN, share, ExpenseSplitType.EXACT), "participants[0].amountOwed");
        assertOnlyViolation(expense(BigDecimal.TEN, share, ExpenseSplitType.EQUAL), "participants[0].amountOwed");
    }

    @Test
    void allowsOmittedShareForEqualSplit() {
        assertTrue(validator.validate(expense(BigDecimal.TEN, null, ExpenseSplitType.EQUAL)).isEmpty());
    }

    private void assertOnlyViolation(Object request, String field) {
        var violations = validator.validate(request);
        assertEquals(1, violations.size());
        assertEquals(field, violations.iterator().next().getPropertyPath().toString());
    }

    private CreateExpenseRequest expense(BigDecimal total, BigDecimal share, ExpenseSplitType type) {
        var participant = new ExpenseParticipantRequest();
        participant.setUserId(2L);
        participant.setAmountOwed(share);

        var request = new CreateExpenseRequest();
        request.setDescription("Lunch");
        request.setPayerId(1L);
        request.setTotalAmount(total);
        request.setSplitType(type);
        request.setParticipants(List.of(participant));
        return request;
    }

    private CreateSettlementRequest settlement(BigDecimal amount) {
        var request = new CreateSettlementRequest();
        request.setReceiverId(2L);
        request.setAmount(amount);
        return request;
    }
}
