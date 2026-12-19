package com.arsh.splitwise.balance.service;

import com.arsh.splitwise.auth.security.CustomUserDetails;
import com.arsh.splitwise.balance.dto.BalanceResponse;
import com.arsh.splitwise.common.exception.NotActiveGroupMemberException;
import com.arsh.splitwise.common.exception.ResourceNotFoundException;
import com.arsh.splitwise.expense.entity.Expense;
import com.arsh.splitwise.expense.entity.ExpenseParticipant;
import com.arsh.splitwise.expense.repository.ExpenseParticipantRepository;
import com.arsh.splitwise.expense.repository.ExpenseRepository;
import com.arsh.splitwise.groups.entity.Group;
import com.arsh.splitwise.groups.entity.GroupMember;
import com.arsh.splitwise.groups.enums.GroupMemberStatus;
import com.arsh.splitwise.groups.repository.GroupMemberRepository;
import com.arsh.splitwise.groups.repository.GroupRepository;
import com.arsh.splitwise.settlement.entity.Settlement;
import com.arsh.splitwise.settlement.repository.SettlementRepository;
import com.arsh.splitwise.user.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class BalanceService {

    private final SettlementRepository settlementRepository;
    private final ExpenseRepository expenseRepository;
    private final ExpenseParticipantRepository expenseParticipantRepository;

    private final GroupRepository groupRepository;
    private final GroupMemberRepository groupMemberRepository;

    @Transactional(readOnly = true)
    public BalanceResponse getMyBalance(Long groupId) {

        User currentUser = getCurrentUser();

        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));

        requireMembership(group, currentUser, "User has no membership in this group");

        Map<Long, BigDecimal> balances = computeGroupBalances(group);

        return buildBalanceResponse(currentUser, balances);
    }

    @Transactional(readOnly = true)
    public List<BalanceResponse> getGroupBalances(Long groupId) {

        User currentUser = getCurrentUser();

        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));

        requireActiveMembership(group, currentUser,
                "User is not an active member of this group");

        Map<Long, BigDecimal> balances = computeGroupBalances(group);

        return groupMemberRepository.findByGroup(group).stream()
                .filter(member -> member.getStatus() == GroupMemberStatus.ACTIVE
                        || balances.getOrDefault(member.getUser().getId(), BigDecimal.ZERO)
                                .compareTo(BigDecimal.ZERO) != 0)
                .map(member -> buildBalanceResponse(member.getUser(), balances))
                .toList();
    }

    // Balance per user = (total paid across expenses) - (total owed across
    // expense participations) + (settlements sent) - (settlements received).
    // Positive => the group owes this person money. Negative => this person
    // owes the group money.
    @Transactional(readOnly = true)
    public Map<Long, BigDecimal> computeGroupBalances(Group group) {

        Map<Long, BigDecimal> balances = new HashMap<>();

        List<Expense> expenses = expenseRepository.findByGroupAndDeletedFalseOrderByCreatedAtDesc(group);

        for (Expense expense : expenses) {
            addToBalance(balances, expense.getPayer().getId(), expense.getTotalAmount());
        }

        List<ExpenseParticipant> participants = expenses.isEmpty()
                ? List.of()
                : expenseParticipantRepository.findByExpenseIn(expenses);

        for (ExpenseParticipant participant : participants) {
            addToBalance(balances, participant.getUser().getId(), participant.getAmountOwed().negate());
        }

        List<Settlement> settlements = settlementRepository.findByGroupOrderByCreatedAtDesc(group);

        for (Settlement settlement : settlements) {
            addToBalance(balances, settlement.getPayer().getId(), settlement.getAmount());
            addToBalance(balances, settlement.getReceiver().getId(), settlement.getAmount().negate());
        }

        return balances;
    }

    private void addToBalance(Map<Long, BigDecimal> balances, Long userId, BigDecimal delta) {
        balances.merge(userId, delta, BigDecimal::add);
    }

    private User getCurrentUser() {
        Authentication authentication =
                SecurityContextHolder.getContext().getAuthentication();

        CustomUserDetails userDetails =
                (CustomUserDetails) authentication.getPrincipal();

        return userDetails.getUser();
    }

    private GroupMember requireMembership(Group group, User user, String errorMessage) {
        return groupMemberRepository.findByGroupAndUser(group, user)
                .orElseThrow(() -> new NotActiveGroupMemberException(errorMessage));
    }

    private void requireActiveMembership(Group group, User user, String errorMessage) {
        GroupMember membership = requireMembership(group, user, errorMessage);
        if (membership.getStatus() != GroupMemberStatus.ACTIVE) {
            throw new NotActiveGroupMemberException(errorMessage);
        }
    }

    private BalanceResponse buildBalanceResponse(User user, Map<Long, BigDecimal> balances) {

        BigDecimal balance = balances.getOrDefault(user.getId(), BigDecimal.ZERO)
                .setScale(2, RoundingMode.HALF_UP);

        return BalanceResponse.builder()
                .userId(user.getId())
                .name(user.getName())
                .email(user.getEmail())
                .balance(balance)
                .build();
    }
}
