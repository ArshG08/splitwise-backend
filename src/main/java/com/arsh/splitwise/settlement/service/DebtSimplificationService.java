package com.arsh.splitwise.settlement.service;

import com.arsh.splitwise.balance.dto.BalanceResponse;
import com.arsh.splitwise.balance.service.BalanceService;
import com.arsh.splitwise.settlement.dto.SettlementSuggestionResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class DebtSimplificationService {

    private final BalanceService balanceService;

    @Transactional(readOnly = true)
    public List<SettlementSuggestionResponse> getSettlementSuggestions(Long groupId) {
        List<BalanceResponse> members = balanceService.getGroupBalances(groupId);
        Map<Long, BigDecimal> balances = new HashMap<>();
        Map<Long, String> names = new HashMap<>();

        for (BalanceResponse member : members) {
            Long userId = member.getUserId();
            if (balances.putIfAbsent(userId, member.getBalance()) != null) {
                throw new IllegalStateException("Duplicate balance for user " + userId);
            }
            names.put(userId, member.getName());
        }

        return simplifyDebts(balances).stream()
                .map(suggestion -> SettlementSuggestionResponse.builder()
                        .payerId(suggestion.getPayerId())
                        .payerName(names.get(suggestion.getPayerId()))
                        .receiverId(suggestion.getReceiverId())
                        .receiverName(names.get(suggestion.getReceiverId()))
                        .amount(suggestion.getAmount())
                        .build())
                .toList();
    }

    public List<SettlementSuggestionResponse> simplifyDebts(Map<Long, BigDecimal> balances) {
        BigDecimal total = balances.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        if (total.signum() != 0) {
            throw new IllegalArgumentException("Net balances must sum to zero");
        }

        List<OutstandingBalance> debtors = new ArrayList<>();
        List<OutstandingBalance> creditors = new ArrayList<>();
        balances.forEach((userId, balance) -> {
            if (balance.signum() < 0) {
                debtors.add(new OutstandingBalance(userId, balance.negate()));
            } else if (balance.signum() > 0) {
                creditors.add(new OutstandingBalance(userId, balance));
            }
        });

        Comparator<OutstandingBalance> order = Comparator
                .comparing((OutstandingBalance member) -> member.remaining)
                .reversed()
                .thenComparing(member -> member.userId);
        debtors.sort(order);
        creditors.sort(order);

        List<SettlementSuggestionResponse> suggestions = new ArrayList<>();
        int debtorIndex = 0;
        int creditorIndex = 0;

        while (debtorIndex < debtors.size() && creditorIndex < creditors.size()) {
            OutstandingBalance debtor = debtors.get(debtorIndex);
            OutstandingBalance creditor = creditors.get(creditorIndex);
            BigDecimal amount = debtor.remaining.min(creditor.remaining);

            suggestions.add(SettlementSuggestionResponse.builder()
                    .payerId(debtor.userId)
                    .receiverId(creditor.userId)
                    .amount(amount)
                    .build());

            debtor.remaining = debtor.remaining.subtract(amount);
            creditor.remaining = creditor.remaining.subtract(amount);
            if (debtor.remaining.signum() == 0) {
                debtorIndex++;
            }
            if (creditor.remaining.signum() == 0) {
                creditorIndex++;
            }
        }

        return suggestions;
    }

    private static class OutstandingBalance {
        private final Long userId;
        private BigDecimal remaining;

        private OutstandingBalance(Long userId, BigDecimal remaining) {
            this.userId = userId;
            this.remaining = remaining;
        }
    }
}
