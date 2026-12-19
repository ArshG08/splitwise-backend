package com.arsh.splitwise.expense;

import com.arsh.splitwise.auth.security.CustomUserDetails;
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
import com.arsh.splitwise.user.entity.User;
import com.arsh.splitwise.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.Mockito.*;

class ExpenseCategoryTest {

    private final JsonMapper mapper = JsonMapper.builder().build();
    private final ExpenseRepository expenses = mock(ExpenseRepository.class);
    private final ExpenseParticipantRepository participants = mock(ExpenseParticipantRepository.class);
    private final GroupRepository groups = mock(GroupRepository.class);
    private final GroupMemberRepository members = mock(GroupMemberRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final ExpenseService service = new ExpenseService(expenses, participants, groups, members, users);
    private final Group group = Group.builder().id(7L).build();
    private final User user = User.builder().id(1L).build();

    @BeforeEach
    void setUp() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(new CustomUserDetails(user), null, List.of()));
        when(groups.findByIdForUpdate(7L)).thenReturn(Optional.of(group));
        when(groups.findById(7L)).thenReturn(Optional.of(group));
        when(members.findByGroupAndUser(group, user))
                .thenReturn(Optional.of(GroupMember.builder().status(GroupMemberStatus.ACTIVE).build()));
        when(users.findById(1L)).thenReturn(Optional.of(user));
        when(expenses.save(any(Expense.class))).thenAnswer(returnsFirstArg());
        when(participants.saveAll(anyList())).thenAnswer(returnsFirstArg());
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest
    @CsvSource({"'{}', OTHER", "'{\"category\":null}', OTHER", "'{\"category\":\"FOOD\"}', FOOD"})
    void savesAndReturnsCategory(String fields, ExpenseCategory expected) {
        var request = mapper.readValue(fields, CreateExpenseRequest.class);
        request.setDescription("Lunch");
        request.setPayerId(1L);
        request.setTotalAmount(BigDecimal.TEN);
        request.setSplitType(ExpenseSplitType.EQUAL);
        var participant = new ExpenseParticipantRequest();
        participant.setUserId(1L);
        request.setParticipants(List.of(participant));

        var result = service.createExpense(7L, request);

        verify(expenses).save(argThat(e -> e.getCategory() == expected));
        assertEquals(expected, result.getCategory());
    }

    @ParameterizedTest
    @EnumSource(ExpenseCategory.class)
    void listAndDetailReturnStoredCategory(ExpenseCategory category) {
        var expense = Expense.builder().id(9L).group(group).payer(user).createdBy(user).category(category).build();
        when(expenses.findByIdAndDeletedFalse(9L)).thenReturn(Optional.of(expense));
        when(expenses.findByGroupAndDeletedFalseOrderByCreatedAtDesc(group)).thenReturn(List.of(expense));

        assertEquals(category, service.getExpenseById(7L, 9L).getCategory());
        assertEquals(category, service.getGroupExpenses(7L).getFirst().getCategory());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"category\":\"INVALID\"}", "{\"category\":1}", "{\"category\":\"1\"}"})
    void rejectsUnknownCategoryDuringJsonBinding(String json) {
        assertThrows(DatabindException.class, () -> mapper.readValue(json, CreateExpenseRequest.class));
    }
}
