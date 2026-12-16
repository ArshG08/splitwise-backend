package com.arsh.splitwise.settlement.service;

import com.arsh.splitwise.balance.dto.BalanceResponse;
import com.arsh.splitwise.balance.service.BalanceService;
import com.arsh.splitwise.common.exception.NotActiveGroupMemberException;
import com.arsh.splitwise.settlement.dto.SettlementSuggestionResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SettlementSuggestionsTest {

    private final BalanceService balanceService = mock(BalanceService.class);
    private final DebtSimplificationService service = new DebtSimplificationService(balanceService);

    @Test
    void readsOnlyTheRequestedGroupOnce() {
        when(balanceService.getGroupBalances(42L)).thenReturn(List.of(
                member(3, "Kim", "-1.00"), member(7, "Ali", "1.00")));

        service.getSettlementSuggestions(42L);

        verify(balanceService).getGroupBalances(42L);
        verifyNoMoreInteractions(balanceService);
    }

    @Test
    void preservesGreedyOrderAmountsAndNamesFromUnorderedBalances() {
        when(balanceService.getGroupBalances(5L)).thenReturn(List.of(
                member(11, "Chen", "-200.00"), member(10, "Bea", "300.00"),
                member(12, "Dev", "-500.00"), member(9, "Ana", "400.00")));

        var result = service.getSettlementSuggestions(5L);

        assertEquals(3, result.size());
        assertSuggestion(result.get(0), 12, "Dev", 9, "Ana", "400.00");
        assertSuggestion(result.get(1), 12, "Dev", 10, "Bea", "100.00");
        assertSuggestion(result.get(2), 11, "Chen", 10, "Bea", "200.00");
    }

    @Test
    void resolvesNamesByIdWhenAmountsAreEqual() {
        when(balanceService.getGroupBalances(8L)).thenReturn(List.of(
                member(4, "Raj", "2.50"), member(2, "Lia", "2.50"),
                member(1, "Sam", "-5.00")));

        var result = service.getSettlementSuggestions(8L);

        assertEquals(2, result.size());
        assertSuggestion(result.getFirst(), 1, "Sam", 2, "Lia", "2.50");
        assertSuggestion(result.getLast(), 1, "Sam", 4, "Raj", "2.50");
    }

    @Test
    void returnsNoSuggestionsForSettledGroup() {
        when(balanceService.getGroupBalances(7L)).thenReturn(List.of(
                member(3, "Kim", "0.00"), member(7, "Ali", "0")));

        assertTrue(service.getSettlementSuggestions(7L).isEmpty());
    }

    @Test
    void retainsFormerCreditorAndRemovedDebtorReturnedByBalanceService() {
        // BalanceResponse carries no status. BalanceService selects the historical rows.
        when(balanceService.getGroupBalances(6L)).thenReturn(List.of(
                member(9, "Active", "-33.34"), member(10, "Former", "66.67"),
                member(11, "Removed", "-33.33")));

        var result = service.getSettlementSuggestions(6L);

        assertEquals(2, result.size());
        assertSuggestion(result.getFirst(), 9, "Active", 10, "Former", "33.34");
        assertSuggestion(result.getLast(), 11, "Removed", 10, "Former", "33.33");
    }

    @Test
    void propagatesMembershipDenialUnchanged() {
        var denial = new NotActiveGroupMemberException("Inactive member");
        when(balanceService.getGroupBalances(5L)).thenThrow(denial);

        assertSame(denial, assertThrows(NotActiveGroupMemberException.class,
                () -> service.getSettlementSuggestions(5L)));
    }

    @Test
    void rejectsInconsistentGroupTotals() {
        when(balanceService.getGroupBalances(5L)).thenReturn(List.of(
                member(1, "Ana", "100.00"), member(2, "Bea", "-99.99")));

        assertThrows(IllegalArgumentException.class, () -> service.getSettlementSuggestions(5L));
    }

    @Test
    void rejectsDuplicateUserIdsInsteadOfOverwritingBalances() {
        when(balanceService.getGroupBalances(5L)).thenReturn(List.of(
                member(1, "Ana", "10.00"), member(1, "Ana", "10.00"),
                member(2, "Bea", "-10.00")));

        assertThrows(IllegalStateException.class, () -> service.getSettlementSuggestions(5L));
    }

    private BalanceResponse member(long id, String name, String balance) {
        return BalanceResponse.builder()
                .userId(id)
                .name(name)
                .balance(new BigDecimal(balance))
                .build();
    }

    private void assertSuggestion(SettlementSuggestionResponse suggestion, long payerId,
                                  String payerName, long receiverId, String receiverName, String amount) {
        assertEquals(payerId, suggestion.getPayerId());
        assertEquals(payerName, suggestion.getPayerName());
        assertEquals(receiverId, suggestion.getReceiverId());
        assertEquals(receiverName, suggestion.getReceiverName());
        assertEquals(new BigDecimal(amount), suggestion.getAmount());
    }
}
