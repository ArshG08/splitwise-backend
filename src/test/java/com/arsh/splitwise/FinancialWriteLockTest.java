package com.arsh.splitwise;

import com.arsh.splitwise.auth.security.CustomUserDetails;
import com.arsh.splitwise.common.exception.GroupStateException;
import com.arsh.splitwise.balance.service.BalanceService;
import com.arsh.splitwise.common.exception.InvalidExpenseException;
import com.arsh.splitwise.common.exception.InvalidSettlementException;
import com.arsh.splitwise.common.exception.NotActiveGroupMemberException;
import com.arsh.splitwise.common.exception.ResourceNotFoundException;
import com.arsh.splitwise.expense.dto.CreateExpenseRequest;
import com.arsh.splitwise.expense.dto.ExpenseParticipantRequest;
import com.arsh.splitwise.expense.entity.Expense;
import com.arsh.splitwise.expense.enums.ExpenseCategory;
import com.arsh.splitwise.expense.enums.ExpenseSplitType;
import com.arsh.splitwise.expense.repository.ExpenseParticipantRepository;
import com.arsh.splitwise.expense.repository.ExpenseRepository;
import com.arsh.splitwise.expense.service.ExpenseService;
import com.arsh.splitwise.groups.entity.Group;
import com.arsh.splitwise.groups.entity.GroupMember;
import com.arsh.splitwise.groups.enums.GroupMemberStatus;
import com.arsh.splitwise.groups.repository.GroupMemberRepository;
import com.arsh.splitwise.groups.repository.GroupRepository;
import com.arsh.splitwise.groups.service.GroupService;
import com.arsh.splitwise.settlement.dto.CreateSettlementRequest;
import com.arsh.splitwise.settlement.entity.Settlement;
import com.arsh.splitwise.settlement.repository.SettlementRepository;
import com.arsh.splitwise.settlement.service.DebtSimplificationService;
import com.arsh.splitwise.settlement.service.SettlementService;
import com.arsh.splitwise.user.entity.User;
import com.arsh.splitwise.user.repository.UserRepository;
import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.Mockito.*;

class FinancialWriteLockTest {

    private final GroupRepository groups = mock(GroupRepository.class);
    private final GroupMemberRepository members = mock(GroupMemberRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final SettlementRepository settlements = mock(SettlementRepository.class);
    private final ExpenseRepository expenses = mock(ExpenseRepository.class);
    private final ExpenseParticipantRepository shares = mock(ExpenseParticipantRepository.class);
    private final BalanceService balances = mock(BalanceService.class);
    private final SettlementService settlementService =
            new SettlementService(settlements, groups, members, users, balances);
    private final ExpenseService expenseService = new ExpenseService(expenses, shares, groups, members, users);
    private final Group group = Group.builder().id(7L).build();
    private final User caller = User.builder().id(1L).build();
    private final User other = User.builder().id(2L).build();

    @BeforeEach
    void setUp() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(new CustomUserDetails(caller), null, List.of()));
        when(groups.findByIdForUpdate(7L)).thenReturn(Optional.of(group));
        when(groups.findById(7L)).thenReturn(Optional.of(group));
        when(members.findByGroupAndUser(eq(group), any(User.class)))
                .thenReturn(Optional.of(GroupMember.builder().status(GroupMemberStatus.ACTIVE).build()));
        when(users.findById(1L)).thenReturn(Optional.of(caller));
        when(users.findById(2L)).thenReturn(Optional.of(other));
        when(settlements.save(any(Settlement.class))).thenAnswer(returnsFirstArg());
        when(expenses.save(any(Expense.class))).thenAnswer(returnsFirstArg());
        when(shares.saveAll(anyList())).thenAnswer(returnsFirstArg());
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void declaresExclusiveLockAndWriteIsolation() throws NoSuchMethodException {
        var lookup = GroupRepository.class.getMethod("findByIdForUpdate", Long.class);
        assertEquals(LockModeType.PESSIMISTIC_WRITE, lookup.getAnnotation(Lock.class).value());
        var settlement = SettlementService.class.getMethod("createSettlement", Long.class, CreateSettlementRequest.class);
        var expense = ExpenseService.class.getMethod("createExpense", Long.class, CreateExpenseRequest.class);
        var update = ExpenseService.class.getMethod("updateExpense", Long.class, Long.class, CreateExpenseRequest.class);
        var delete = ExpenseService.class.getMethod("deleteExpense", Long.class, Long.class);
        for (var writer : List.of(settlement, expense, update, delete)) {
            var transaction = writer.getAnnotation(Transactional.class);
            assertEquals(Isolation.READ_COMMITTED, transaction.isolation());
            assertFalse(transaction.readOnly());
        }
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "Equal debt and credit,   -12.34, 12.34, 12.34",
            "Partial settlement,      -50.00, 30.00, 10.25",
            "Exact receiver credit,   -50.00, 30.00, 30.00",
            "Exact payer debt,        -20.00, 30.00, 20.00",
            "One cent settlement,      -0.01,  0.01,  0.01",
            "Equivalent scales,       -10.00,  10.0,    10"
    })
    void settlementLocksBeforeMembershipAndSavesAuthenticatedPayment(
            String scenario, BigDecimal payerBalance, BigDecimal receiverBalance, BigDecimal amount) {
        when(balances.computeGroupBalances(group)).thenReturn(Map.of(
                1L, payerBalance, 2L, receiverBalance, 3L, payerBalance.add(receiverBalance).negate()));
        var request = payment(2L);
        request.setAmount(amount);
        request.setDescription("Shared dinner");

        var response = settlementService.createSettlement(7L, request);

        var saved = ArgumentCaptor.forClass(Settlement.class);
        var order = inOrder(groups, members, users, balances, settlements);
        order.verify(groups).findByIdForUpdate(7L);
        order.verify(members).findByGroupAndUser(group, caller);
        order.verify(users).findById(2L);
        order.verify(members).findByGroupAndUser(group, other);
        order.verify(balances).computeGroupBalances(group);
        order.verify(settlements, times(1)).save(saved.capture());
        verifyNoMoreInteractions(groups, members, users, balances, settlements);
        assertSame(group, saved.getValue().getGroup());
        assertSame(caller, saved.getValue().getCreatedBy());
        assertSame(caller, saved.getValue().getPayer());
        assertSame(other, saved.getValue().getReceiver());
        assertEquals(amount, saved.getValue().getAmount());
        assertEquals(7L, response.getGroupId());
        assertEquals(1L, response.getPayerId());
        assertEquals(2L, response.getReceiverId());
        assertEquals(amount, response.getAmount());
        assertEquals("Shared dinner", response.getDescription());
    }

    @Test
    void updateLocksGroupAndReplacesSharesAfterValidation() {
        var existing = existingExpense();
        var request = expense(ExpenseSplitType.EXACT);
        request.setDescription("Updated lunch");
        request.setCategory(ExpenseCategory.FOOD);

        var response = expenseService.updateExpense(7L, 9L, request);

        var order = inOrder(groups, members, expenses, shares);
        order.verify(groups).findByIdForUpdate(7L);
        order.verify(members).findByGroupAndUser(group, caller);
        order.verify(expenses).findByIdAndDeletedFalse(9L);
        order.verify(members).findByGroupAndUser(group, other);
        order.verify(members).findByGroupAndUser(group, caller);
        order.verify(members).findByGroupAndUser(group, other);
        order.verify(shares).deleteByExpense(existing);
        order.verify(expenses).save(existing);
        order.verify(shares).saveAll(anyList());
        assertEquals(9L, response.getId());
        assertEquals(7L, response.getGroupId());
        assertEquals(1L, response.getCreatedById());
        assertEquals(existing.getCreatedAt(), response.getCreatedAt());
        assertEquals(2L, response.getPayerId());
        assertEquals("Updated lunch", response.getDescription());
        assertEquals(ExpenseCategory.FOOD, response.getCategory());
        assertEquals(ExpenseSplitType.EXACT, response.getSplitType());
        assertEquals(new BigDecimal("10.01"), response.getTotalAmount());
        assertEquals(2, response.getParticipants().size());
        assertEquals(new BigDecimal("2.01"), response.getParticipants().getFirst().getAmountOwed());
    }

    @Test
    void updatePreservesCategoryWhenOmitted() {
        existingExpense();
        var response = expenseService.updateExpense(7L, 9L, expense(ExpenseSplitType.EQUAL));
        assertEquals(ExpenseCategory.OTHER, response.getCategory());
    }

    @Test
    void activeNonCreatorCannotEdit() {
        existingExpense().setCreatedBy(other);
        assertThrows(AccessDeniedException.class,
                () -> expenseService.updateExpense(7L, 9L, expense(ExpenseSplitType.EQUAL)));
        verifyNoInteractions(users, shares);
        verify(expenses, never()).save(any());
    }

    @ParameterizedTest
    @EnumSource(value = GroupMemberStatus.class, names = {"LEFT", "REMOVED"})
    void formerCreatorCannotEdit(GroupMemberStatus status) {
        membership(caller, status);
        assertThrows(NotActiveGroupMemberException.class,
                () -> expenseService.updateExpense(7L, 9L, expense(ExpenseSplitType.EQUAL)));
        verifyNoInteractions(expenses, users, shares);
    }

    @Test
    void updateRejectsExpenseFromAnotherGroup() {
        existingExpense().setGroup(Group.builder().id(8L).build());
        assertThrows(ResourceNotFoundException.class,
                () -> expenseService.updateExpense(7L, 9L, expense(ExpenseSplitType.EQUAL)));
        verifyNoInteractions(users, shares);
        verify(expenses, never()).save(any());
    }

    @Test
    void invalidUpdatesLeaveExpenseAndAllocationsUntouched() {
        var existing = existingExpense();
        var request = expense(ExpenseSplitType.EXACT);
        request.setTotalAmount(BigDecimal.ONE);
        assertThrows(InvalidExpenseException.class, () -> expenseService.updateExpense(7L, 9L, request));

        var duplicate = expense(ExpenseSplitType.EQUAL);
        duplicate.getParticipants().getLast().setUserId(1L);
        assertThrows(InvalidExpenseException.class, () -> expenseService.updateExpense(7L, 9L, duplicate));

        assertEquals(BigDecimal.TEN, existing.getTotalAmount());
        assertSame(caller, existing.getPayer());
        verifyNoInteractions(shares);
        verify(expenses, never()).save(any());
    }

    @Test
    void deleteLocksGroupAndOnlyMarksExpenseDeleted() {
        var existing = existingExpense();
        assertFalse(existing.isDeleted());
        expenseService.deleteExpense(7L, 9L);

        var order = inOrder(groups, members, expenses);
        order.verify(groups).findByIdForUpdate(7L);
        order.verify(members).findByGroupAndUser(group, caller);
        order.verify(expenses).findByIdAndDeletedFalse(9L);
        assertTrue(existing.isDeleted());
        verifyNoMoreInteractions(expenses);
        verifyNoInteractions(shares, settlements);
    }

    @Test
    void missingOrDeletedExpenseCannotBeReadUpdatedOrDeleted() {
        assertThrows(ResourceNotFoundException.class, () -> expenseService.getExpenseById(7L, 9L));
        assertThrows(ResourceNotFoundException.class,
                () -> expenseService.updateExpense(7L, 9L, expense(ExpenseSplitType.EQUAL)));
        assertThrows(ResourceNotFoundException.class, () -> expenseService.deleteExpense(7L, 9L));
        verifyNoInteractions(shares);
    }

    @Test
    void nonCreatorCannotDelete() {
        var existing = existingExpense();
        existing.setCreatedBy(other);
        assertThrows(AccessDeniedException.class, () -> expenseService.deleteExpense(7L, 9L));
        assertFalse(existing.isDeleted());
    }

    @Test
    void cannotDeleteAcrossGroups() {
        var existing = existingExpense();
        existing.setGroup(Group.builder().id(8L).build());
        assertThrows(ResourceNotFoundException.class, () -> expenseService.deleteExpense(7L, 9L));
        assertFalse(existing.isDeleted());
    }

    @ParameterizedTest
    @EnumSource(value = GroupMemberStatus.class, names = {"LEFT", "REMOVED"})
    void formerCreatorCannotDelete(GroupMemberStatus status) {
        membership(caller, status);
        assertThrows(NotActiveGroupMemberException.class, () -> expenseService.deleteExpense(7L, 9L));
        verifyNoInteractions(expenses, shares);
    }

    private Expense existingExpense() {
        var existing = Expense.builder().id(9L).group(group).createdBy(caller).payer(caller)
                .totalAmount(BigDecimal.TEN).category(ExpenseCategory.OTHER).splitType(ExpenseSplitType.EQUAL).build();
        existing.setCreatedAt(java.time.LocalDateTime.of(2026, 1, 1, 12, 0));
        when(expenses.findByIdAndDeletedFalse(9L)).thenReturn(Optional.of(existing));
        return existing;
    }

    @Test
    void expenseLocksBeforeMembershipAndDistributesRemainder() {
        var response = expenseService.createExpense(7L, expense(ExpenseSplitType.EQUAL));

        var order = inOrder(groups, members, users, expenses, shares);
        order.verify(groups).findByIdForUpdate(7L);
        order.verify(members).findByGroupAndUser(group, caller);
        order.verify(users).findById(2L);
        order.verify(members).findByGroupAndUser(group, other);
        order.verify(users).findById(1L);
        order.verify(members).findByGroupAndUser(group, caller);
        order.verify(users).findById(2L);
        order.verify(members).findByGroupAndUser(group, other);
        order.verify(expenses).save(argThat(e -> e.getCreatedBy() == caller && e.getGroup() == group));
        order.verify(shares).saveAll(anyList());
        verifyNoMoreInteractions(groups, members, users, expenses, shares);
        assertEquals(2L, response.getPayerId());
        assertEquals(new BigDecimal("5.01"), response.getParticipants().get(0).getAmountOwed());
        assertEquals(new BigDecimal("5.00"), response.getParticipants().get(1).getAmountOwed());
    }

    @Test
    void equalSplitDistributesAllOneHundredAcrossThreeParticipants() {
        var request = expense(ExpenseSplitType.EQUAL);
        request.setTotalAmount(new BigDecimal("100"));
        var third = new ExpenseParticipantRequest();
        third.setUserId(3L);
        when(users.findById(3L)).thenReturn(Optional.of(User.builder().id(3L).build()));
        request.setParticipants(List.of(request.getParticipants().get(0), request.getParticipants().get(1), third));

        var participants = expenseService.createExpense(7L, request).getParticipants();

        assertEquals(3, participants.size());
        assertEquals(new BigDecimal("33.34"), participants.get(0).getAmountOwed());
        assertEquals(new BigDecimal("33.33"), participants.get(1).getAmountOwed());
        assertEquals(new BigDecimal("33.33"), participants.get(2).getAmountOwed());
    }

    @Test
    void exactSplitRequiresEveryShareBeforeSaving() {
        var request = expense(ExpenseSplitType.EXACT);
        request.getParticipants().getFirst().setAmountOwed(null);

        assertThrows(InvalidExpenseException.class, () -> expenseService.createExpense(7L, request));
        verifyNoInteractions(expenses, shares);
    }

    @Test
    void exactSplitPreservesShares() {
        var result = expenseService.createExpense(7L, expense(ExpenseSplitType.EXACT));
        verify(groups).findByIdForUpdate(7L);
        assertEquals(new BigDecimal("2.01"), result.getParticipants().get(0).getAmountOwed());
        assertEquals(new BigDecimal("8.00"), result.getParticipants().get(1).getAmountOwed());
    }

    @Test
    void missingGroupStopsBothWritesBeforeMembershipLookup() {
        assertThrows(ResourceNotFoundException.class, () -> settlementService.createSettlement(8L, payment(2L)));
        assertThrows(ResourceNotFoundException.class, () -> expenseService.createExpense(8L, expense(ExpenseSplitType.EQUAL)));
        verify(groups, times(2)).findByIdForUpdate(8L);
        verifyNoInteractions(members, users, expenses, shares, balances, settlements);
    }

    @Test
    void formerMemberCannotCreateExpenses() {
        when(members.findByGroupAndUser(group, caller))
                .thenReturn(Optional.of(GroupMember.builder().status(GroupMemberStatus.LEFT).build()));
        assertThrows(NotActiveGroupMemberException.class, () -> expenseService.createExpense(7L, expense(ExpenseSplitType.EQUAL)));
        verifyNoInteractions(users, balances, settlements, expenses, shares);
    }

    @Test
    void rejectsSelfSettlement() {
        assertThrows(InvalidSettlementException.class, () -> settlementService.createSettlement(7L, payment(1L)));
        verifyNoInteractions(balances, settlements);
    }

    @ParameterizedTest
    @CsvSource({"LEFT, ACTIVE", "REMOVED, ACTIVE", "ACTIVE, REMOVED", "ACTIVE, LEFT", "LEFT, REMOVED"})
    void historicalMembersCanSettleOutstandingDebt(GroupMemberStatus payer, GroupMemberStatus receiver) {
        membership(caller, payer);
        membership(other, receiver);
        when(balances.computeGroupBalances(group)).thenReturn(Map.of(
                1L, new BigDecimal("-12.34"), 2L, new BigDecimal("12.34")));

        var response = settlementService.createSettlement(7L, payment(2L));

        assertEquals(1L, response.getPayerId());
        assertEquals(2L, response.getReceiverId());
        assertEquals(7L, response.getGroupId());
        assertEquals(new BigDecimal("12.34"), response.getAmount());
        var order = inOrder(groups, balances, settlements);
        order.verify(groups).findByIdForUpdate(7L);
        order.verify(balances).computeGroupBalances(group);
        order.verify(settlements).save(argThat(s -> s.getPayer() == caller && s.getReceiver() == other
                && s.getGroup() == group && s.getAmount().equals(response.getAmount())));
        verifyNoMoreInteractions(settlements);
        verify(members, never()).save(any());
    }

    @ParameterizedTest
    @CsvSource({"LEFT, 0.00", "REMOVED, -12.33"})
    void formerPayerCannotExceedDebt(GroupMemberStatus status, BigDecimal debt) {
        membership(caller, status);
        when(balances.computeGroupBalances(group)).thenReturn(Map.of(
                1L, debt, 2L, new BigDecimal("20.00"), 3L, new BigDecimal("-20.00").subtract(debt)));

        assertThrows(InvalidSettlementException.class, () -> settlementService.createSettlement(7L, payment(2L)));
        verifyNoInteractions(settlements);
    }

    @ParameterizedTest
    @EnumSource(value = GroupMemberStatus.class, names = {"LEFT", "REMOVED"})
    void formerMembersCanReadOnlyTheirOwnBalance(GroupMemberStatus status) {
        membership(caller, status);
        var service = new BalanceService(settlements, expenses, shares, groups, members);
        var suggestions = new DebtSimplificationService(service);
        var groupService = new GroupService(groups, members, users, balances);
        when(settlements.findByGroupOrderByCreatedAtDesc(group)).thenReturn(List.of(
                Settlement.builder().payer(other).receiver(caller).amount(BigDecimal.TEN).build()));

        var own = service.getMyBalance(7L);
        assertEquals(1L, own.getUserId());
        assertEquals(new BigDecimal("-10.00"), own.getBalance());
        assertThrows(NotActiveGroupMemberException.class, () -> service.getGroupBalances(7L));
        assertThrows(NotActiveGroupMemberException.class, () -> suggestions.getSettlementSuggestions(7L));
        assertThrows(NotActiveGroupMemberException.class, () -> settlementService.getGroupSettlements(7L));
        assertThrows(NotActiveGroupMemberException.class, () -> expenseService.getGroupExpenses(7L));
        assertThrows(NotActiveGroupMemberException.class, () -> groupService.getGroupMembers(7L));
        verify(members, never()).findByGroup(group);
    }

    private void membership(User user, GroupMemberStatus status) {
        when(members.findByGroupAndUser(group, user))
                .thenReturn(Optional.of(GroupMember.builder().status(status).build()));
    }

    @Test
    void nonmemberCannotSettleOrReadPersonalBalance() {
        when(members.findByGroupAndUser(group, caller)).thenReturn(Optional.empty());
        var service = new BalanceService(settlements, expenses, shares, groups, members);

        assertThrows(NotActiveGroupMemberException.class,
                () -> settlementService.createSettlement(7L, payment(2L)));
        assertThrows(NotActiveGroupMemberException.class, () -> service.getMyBalance(7L));
        verifyNoInteractions(users, balances, settlements, expenses, shares);
    }

    @Test
    void receiverWithoutMembershipIsRejectedBeforeReadingBalances() {
        when(members.findByGroupAndUser(group, other)).thenReturn(Optional.empty());

        assertThrows(NotActiveGroupMemberException.class,
                () -> settlementService.createSettlement(7L, payment(2L)));
        verifyNoInteractions(balances, settlements);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "One cent above payer debt, -12.33, 20.00, Settlement amount cannot exceed 12.33",
            "Positive payer balance,      1.00, 20.00, Payer has no outstanding debt in this group",
            "Zero payer balance,          0.00, 20.00, Payer has no outstanding debt in this group",
            "Negative receiver balance, -20.00, -1.00, Receiver has no outstanding credit in this group",
            "Zero receiver balance,     -20.00,  0.00, Receiver has no outstanding credit in this group"
    })
    void rejectsInvalidBalancesBeforeSaving(String scenario, BigDecimal payerBalance,
                                            BigDecimal receiverBalance, String expectedMessage) {
        when(balances.computeGroupBalances(group)).thenReturn(Map.of(
                1L, payerBalance, 2L, receiverBalance, 3L, payerBalance.add(receiverBalance).negate()));

        var error = assertThrows(InvalidSettlementException.class,
                () -> settlementService.createSettlement(7L, payment(2L)));
        assertEquals(expectedMessage, error.getMessage());
        verifyNoInteractions(settlements);
    }

    @Test
    void missingPayerBalanceMeansNoDebt() {
        when(balances.computeGroupBalances(group)).thenReturn(Map.of(2L, BigDecimal.TEN, 3L, BigDecimal.TEN.negate()));

        var error = assertThrows(InvalidSettlementException.class,
                () -> settlementService.createSettlement(7L, payment(2L)));
        assertEquals("Payer has no outstanding debt in this group", error.getMessage());
        verifyNoInteractions(settlements);
    }

    @Test
    void missingReceiverBalanceMeansNoCredit() {
        when(balances.computeGroupBalances(group)).thenReturn(Map.of(1L, BigDecimal.TEN.negate(), 3L, BigDecimal.TEN));

        var error = assertThrows(InvalidSettlementException.class,
                () -> settlementService.createSettlement(7L, payment(2L)));
        assertEquals("Receiver has no outstanding credit in this group", error.getMessage());
        verifyNoInteractions(settlements);
    }

    @Test
    void rejectsPaymentAboveLockedReceiverCreditBeforeSaving() {
        when(balances.computeGroupBalances(group)).thenReturn(Map.of(
                1L, new BigDecimal("-20.00"), 2L, new BigDecimal("12.33"), 3L, new BigDecimal("7.67")));

        var error = assertThrows(InvalidSettlementException.class,
                () -> settlementService.createSettlement(7L, payment(2L)));
        assertEquals("Settlement amount cannot exceed 12.33", error.getMessage());
        verify(balances).computeGroupBalances(group);
        verifyNoInteractions(settlements);
    }

    @Test
    void rejectsIncorrectExactTotal() {
        var request = expense(ExpenseSplitType.EXACT);
        request.setTotalAmount(BigDecimal.TEN);
        assertThrows(InvalidExpenseException.class, () -> expenseService.createExpense(7L, request));
        verifyNoInteractions(expenses, shares);
    }

    private CreateSettlementRequest payment(Long receiverId) {
        var request = new CreateSettlementRequest();
        request.setReceiverId(receiverId);
        request.setAmount(new BigDecimal("12.34"));
        return request;
    }

    private CreateExpenseRequest expense(ExpenseSplitType type) {
        var request = new CreateExpenseRequest();
        request.setTotalAmount(new BigDecimal("10.01"));
        request.setPayerId(2L);
        request.setSplitType(type);
        var first = new ExpenseParticipantRequest();
        first.setUserId(1L);
        var second = new ExpenseParticipantRequest();
        second.setUserId(2L);
        if (type == ExpenseSplitType.EXACT) {
            first.setAmountOwed(new BigDecimal("2.01"));
            second.setAmountOwed(new BigDecimal("8.00"));
        }
        request.setParticipants(List.of(first, second));
        return request;
    }

    @Test
    void archivedGroupRejectsAllFinancialWrites() {
        group.setArchived(true);
        var request = expense(ExpenseSplitType.EQUAL);
        assertThrows(GroupStateException.class, () -> expenseService.createExpense(7L, request));
        assertThrows(GroupStateException.class, () -> expenseService.updateExpense(7L, 9L, request));
        assertThrows(GroupStateException.class, () -> expenseService.deleteExpense(7L, 9L));
        assertThrows(GroupStateException.class, () -> settlementService.createSettlement(7L, payment(2L)));
        verify(groups, times(4)).findByIdForUpdate(7L);
        verifyNoInteractions(expenses, shares, settlements, balances);
    }
}
