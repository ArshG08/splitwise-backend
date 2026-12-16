package com.arsh.splitwise.settlement.service;

import com.arsh.splitwise.balance.service.BalanceService;
import com.arsh.splitwise.settlement.dto.SettlementSuggestionResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class DebtSimplificationServiceTest {

    private final DebtSimplificationService service = new DebtSimplificationService(mock(BalanceService.class));

    @Test
    void emptyInputReturnsNoSuggestions() {
        assertTrue(service.simplifyDebts(Map.of()).isEmpty());
    }

    @Test
    void ignoresZeroBalancesAtDifferentScales() {
        assertTrue(service.simplifyDebts(balances("0", "0.00", "0.000")).isEmpty());
    }

    @Test
    void settlesOneDebtorAndOneCreditor() {
        var result = service.simplifyDebts(balances("-50", "50"));
        assertEquals(1, result.size());
        assertTransfer(result.getFirst(), 1, 2, "50");
        assertNull(result.getFirst().getPayerName());
        assertNull(result.getFirst().getReceiverName());
    }

    @Test
    void keepsInitialOrderAfterPartialPayment() {
        var result = service.simplifyDebts(balances("400.00", "300.00", "-200.00", "-500.00"));
        assertEquals(3, result.size());
        assertTransfer(result.get(0), 4, 1, "400.00");
        assertTransfer(result.get(1), 4, 2, "100.00");
        assertTransfer(result.get(2), 3, 2, "200.00");
    }

    @Test
    void preservesPrecisionAcrossDifferentScales() {
        var result = service.simplifyDebts(balances("-0.3001", "0.20", "0.10010"));
        assertEquals(2, result.size());
        assertTransfer(result.getFirst(), 1, 2, "0.2");
        assertTransfer(result.getLast(), 1, 3, "0.1001");
    }

    @Test
    void breaksTiesByAscendingIdOnBothSides() {
        var input = new LinkedHashMap<Long, BigDecimal>();
        input.put(9L, new BigDecimal("-7.00"));
        input.put(8L, new BigDecimal("7.0"));
        input.put(3L, new BigDecimal("-7"));
        input.put(2L, new BigDecimal("7.00"));

        var result = service.simplifyDebts(input);
        assertEquals(2, result.size());
        assertTransfer(result.getFirst(), 3, 2, "7");
        assertTransfer(result.getLast(), 9, 8, "7");
    }

    @Test
    void rejectsNonZeroTotalsInEitherDirection() {
        assertThrows(IllegalArgumentException.class,
                () -> service.simplifyDebts(balances("10", "-9.999")));
        assertThrows(IllegalArgumentException.class,
                () -> service.simplifyDebts(balances("-10", "9.999")));
    }

    @Test
    void leavesOriginalMapUnchanged() {
        var input = balances("400.00", "300.00", "-200", "-500", "0");
        var original = Map.copyOf(input);
        service.simplifyDebts(input);
        assertEquals(original, input);
    }

    @Test
    void applyingTransfersSettlesEveryMember() {
        var input = balances("-33.34", "66.67", "-33.33", "0", "12.15", "-12.15");
        var remaining = new HashMap<>(input);
        for (var transfer : service.simplifyDebts(input)) {
            assertTrue(transfer.getAmount().signum() > 0);
            assertNotEquals(transfer.getPayerId(), transfer.getReceiverId());
            remaining.merge(transfer.getPayerId(), transfer.getAmount(), BigDecimal::add);
            remaining.merge(transfer.getReceiverId(), transfer.getAmount().negate(), BigDecimal::add);
        }
        remaining.forEach((id, amount) -> assertEquals(0, amount.signum(), "User " + id));
    }

    @Test
    void respectsUpperBoundForTwoToOneHundredNonzeroMembers() {
        for (int n = 2; n <= 100; n++) {
            var input = new HashMap<Long, BigDecimal>();
            input.put(0L, BigDecimal.ZERO);
            input.put(1L, BigDecimal.valueOf(n - 1));
            for (long id = 2; id <= n; id++) {
                input.put(id, BigDecimal.ONE.negate());
            }
            // One creditor and n - 1 debtors attain the bound exactly.
            assertEquals(n - 1, service.simplifyDebts(input).size());
        }
    }

    private Map<Long, BigDecimal> balances(String... amounts) {
        var input = new LinkedHashMap<Long, BigDecimal>();
        for (int i = 0; i < amounts.length; i++) {
            input.put(i + 1L, new BigDecimal(amounts[i]));
        }
        return input;
    }

    private void assertTransfer(SettlementSuggestionResponse transfer,
                                long payerId, long receiverId, String amount) {
        assertEquals(payerId, transfer.getPayerId());
        assertEquals(receiverId, transfer.getReceiverId());
        assertEquals(0, new BigDecimal(amount).compareTo(transfer.getAmount()));
    }
}
