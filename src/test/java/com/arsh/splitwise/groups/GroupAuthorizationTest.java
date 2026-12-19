package com.arsh.splitwise.groups;

import com.arsh.splitwise.auth.security.CustomUserDetails;
import com.arsh.splitwise.common.exception.GroupStateException;
import com.arsh.splitwise.common.exception.DuplicateMembershipException;
import com.arsh.splitwise.common.exception.NotActiveGroupMemberException;
import com.arsh.splitwise.groups.dto.AddMemberRequest;
import com.arsh.splitwise.groups.dto.GroupResponse;
import com.arsh.splitwise.groups.dto.UpdateGroupRequest;
import com.arsh.splitwise.balance.service.BalanceService;
import com.arsh.splitwise.groups.entity.Group;
import com.arsh.splitwise.groups.entity.GroupMember;
import com.arsh.splitwise.groups.enums.GroupMemberStatus;
import com.arsh.splitwise.groups.enums.GroupRole;
import com.arsh.splitwise.groups.repository.GroupMemberRepository;
import com.arsh.splitwise.groups.repository.GroupRepository;
import com.arsh.splitwise.groups.service.GroupService;
import com.arsh.splitwise.user.entity.User;
import com.arsh.splitwise.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.util.Map;
import java.util.List;
import java.util.Optional;

import static com.arsh.splitwise.groups.enums.GroupMemberStatus.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GroupAuthorizationTest {
    private final GroupRepository groups = mock(GroupRepository.class);
    private final GroupMemberRepository members = mock(GroupMemberRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final BalanceService balances = mock(BalanceService.class);
    private final GroupService service = new GroupService(groups, members, users, balances);
    private final User caller = User.builder().id(1L).build();
    private final User other = User.builder().id(2L).build();
    private final Group group = Group.builder().id(7L).owner(caller).build();

    @BeforeEach
    void authenticate() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(new CustomUserDetails(caller), null, List.of()));
        when(groups.findByIdForUpdate(7L)).thenReturn(Optional.of(group));
        when(groups.findById(7L)).thenReturn(Optional.of(group));
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void listsOnlyActiveGroups() {
        when(members.findByUser(caller)).thenReturn(List.of(
                GroupMember.builder().group(group).status(ACTIVE).build(),
                GroupMember.builder().group(Group.builder().id(8L).build()).status(LEFT).build(),
                GroupMember.builder().group(Group.builder().id(9L).build()).status(REMOVED).build()));

        assertEquals(List.of(7L), service.getMyGroups().stream().map(GroupResponse::getId).toList());
    }

    @Test
    void nonmemberCannotReadRoster() {
        assertThrows(NotActiveGroupMemberException.class, () -> service.getGroupMembers(7L));
        verify(members, never()).findByGroup(group);
    }

    @ParameterizedTest
    @EnumSource(value = GroupMemberStatus.class, names = {"LEFT", "REMOVED"})
    void inactiveMembershipDeniesRosterAndManagement(GroupMemberStatus status) {
        when(members.findByGroupAndUser(group, caller)).thenReturn(Optional.of(
                GroupMember.builder().role(GroupRole.OWNER).status(status).build()));
        assertThrows(NotActiveGroupMemberException.class, () -> service.getGroupMembers(7L));
        assertThrows(NotActiveGroupMemberException.class, () -> service.removeMember(7L, 2L));
        assertThrows(NotActiveGroupMemberException.class, () -> service.addMember(7L, new AddMemberRequest()));
        verifyNoInteractions(users);
    }

    @ParameterizedTest
    @EnumSource(GroupRole.class)
    void activeNonOwnerCanReadRosterButCannotManageEvenWithOwnerRole(GroupRole role) {
        group.setOwner(other);
        var member = GroupMember.builder().user(caller).role(role).status(ACTIVE).build();
        when(members.findByGroupAndUser(group, caller)).thenReturn(Optional.of(member));
        when(members.findByGroup(group)).thenReturn(List.of(member));
        assertEquals(1, service.getGroupMembers(7L).size());
        assertThrows(AccessDeniedException.class, () -> service.addMember(7L, new AddMemberRequest()));
        assertThrows(AccessDeniedException.class, () -> service.removeMember(7L, 2L));
        verifyNoInteractions(users);
    }

    @Test
    void ownerIdAloneDoesNotGrantManagement() {
        when(members.findByGroupAndUser(group, caller)).thenReturn(Optional.of(
                GroupMember.builder().role(GroupRole.MEMBER).status(ACTIVE).build()));
        assertThrows(AccessDeniedException.class, () -> service.removeMember(7L, 2L));
    }

    @ParameterizedTest
    @EnumSource(value = GroupMemberStatus.class, names = {"LEFT", "REMOVED"})
    void removalPreservesHistoricalStatus(GroupMemberStatus status) {
        when(members.findByGroupAndUser(group, caller)).thenReturn(Optional.of(
                GroupMember.builder().role(GroupRole.OWNER).status(ACTIVE).build()));
        when(users.findById(2L)).thenReturn(Optional.of(other));
        var target = GroupMember.builder().status(status).build();
        when(members.findByGroupAndUser(group, other)).thenReturn(Optional.of(target));

        assertThrows(NotActiveGroupMemberException.class, () -> service.removeMember(7L, 2L));
        assertEquals(status, target.getStatus());
        verify(members, never()).save(any());
    }

    private AddMemberRequest memberRequest() {
        when(members.findByGroupAndUser(group, caller)).thenReturn(Optional.of(
                GroupMember.builder().role(GroupRole.OWNER).status(ACTIVE).build()));
        var request = new AddMemberRequest();
        request.setEmail("member@example.com");
        when(users.findByEmail(request.getEmail())).thenReturn(Optional.of(other));
        return request;
    }

    @Test
    void createsActiveMemberAfterLockingGroup() {
        service.addMember(7L, memberRequest());

        var order = inOrder(groups, members);
        order.verify(groups).findByIdForUpdate(7L);
        order.verify(members).findByGroupAndUser(group, caller);
        order.verify(members).findByGroupAndUser(group, other);
        order.verify(members).save(argThat(m -> m.getUser() == other && m.getGroup() == group
                && m.getStatus() == ACTIVE && m.getRole() == GroupRole.MEMBER));
    }

    @Test
    void duplicateAddCannotChangeActiveRole() {
        var request = memberRequest();
        var member = GroupMember.builder().role(GroupRole.ADMIN).status(ACTIVE).build();
        when(members.findByGroupAndUser(group, other)).thenReturn(Optional.of(member));

        assertThrows(DuplicateMembershipException.class, () -> service.addMember(7L, request));
        assertEquals(GroupRole.ADMIN, member.getRole());
        verify(members, never()).save(any());
    }

    @ParameterizedTest
    @EnumSource(value = GroupMemberStatus.class, names = {"LEFT", "REMOVED"})
    void reactivatesSameMembershipWithoutRestoringPrivileges(GroupMemberStatus status) {
        var request = memberRequest();
        var member = GroupMember.builder().id(11L).role(GroupRole.ADMIN).status(status).build();
        when(members.findByGroupAndUser(group, other)).thenReturn(Optional.of(member));

        service.addMember(7L, request);

        verify(members).save(same(member));
        assertEquals(11L, member.getId());
        assertEquals(ACTIVE, member.getStatus());
        assertEquals(GroupRole.MEMBER, member.getRole());
    }

    @Test
    void rosterOnlyContainsActiveMembers() {
        var owner = GroupMember.builder().user(caller).status(ACTIVE).build();
        when(members.findByGroupAndUser(group, caller)).thenReturn(Optional.of(owner));
        when(members.findByGroup(group)).thenReturn(List.of(owner,
                GroupMember.builder().user(other).status(LEFT).build(),
                GroupMember.builder().user(User.builder().id(3L).build()).status(REMOVED).build()));

        var roster = service.getGroupMembers(7L);
        assertEquals(1, roster.size());
        assertEquals(caller.getId(), roster.getFirst().getUserId());
    }

    @Test
    void ownerCannotLeaveOrBeRemoved() {
        when(members.findByGroupAndUser(group, caller)).thenReturn(Optional.of(
                GroupMember.builder().role(GroupRole.OWNER).status(ACTIVE).build()));
        when(users.findById(1L)).thenReturn(Optional.of(caller));
        assertEquals("Owner cannot leave the group",
                assertThrows(AccessDeniedException.class, () -> service.leaveGroup(7L)).getMessage());
        assertEquals("Owner cannot be removed from the group",
                assertThrows(AccessDeniedException.class, () -> service.removeMember(7L, 1L)).getMessage());
        verify(members, never()).save(any());
    }

    @Test
    void ownerCanUpdateNameWithoutChangingDescription() {
        memberRequest();
        group.setDescription("Trip");
        var request = new UpdateGroupRequest();
        request.setName("  Weekend  ");
        var response = service.updateGroup(7L, request);
        assertEquals("Weekend", response.getName());
        assertEquals("Trip", response.getDescription());
        assertFalse(response.isArchived());
    }

    @Test
    void nonOwnerCannotChangeGroupOrReadBalancesThroughArchive() {
        group.setOwner(other);
        when(members.findByGroupAndUser(group, caller)).thenReturn(Optional.of(
                GroupMember.builder().role(GroupRole.MEMBER).status(ACTIVE).build()));
        assertThrows(AccessDeniedException.class, () -> service.updateGroup(7L, new UpdateGroupRequest()));
        assertThrows(AccessDeniedException.class, () -> service.archiveGroup(7L));
        assertThrows(AccessDeniedException.class, () -> service.restoreGroup(7L));
        verifyNoInteractions(balances);
    }

    @Test
    void checksAllBalancesAfterLockAndAuthorization() {
        memberRequest();
        when(balances.computeGroupBalances(group)).thenReturn(Map.of(
                3L, BigDecimal.TEN, 4L, BigDecimal.TEN.negate()));
        assertThrows(GroupStateException.class, () -> service.archiveGroup(7L));
        var order = inOrder(groups, members, balances);
        order.verify(groups).findByIdForUpdate(7L);
        order.verify(members).findByGroupAndUser(group, caller);
        order.verify(balances).computeGroupBalances(group);
        assertFalse(group.isArchived());
    }

    @Test
    void settledGroupCanBeArchivedAndRestoredOnce() {
        memberRequest();
        when(balances.computeGroupBalances(group)).thenReturn(Map.of(1L, new BigDecimal("0.00")));
        assertTrue(service.archiveGroup(7L).isArchived());
        assertThrows(GroupStateException.class, () -> service.archiveGroup(7L));
        assertFalse(service.restoreGroup(7L).isArchived());
        assertThrows(GroupStateException.class, () -> service.restoreGroup(7L));
    }

    @Test
    void archivedGroupsBlockDetailAndMembershipWrites() {
        var request = memberRequest();
        group.setArchived(true);
        assertThrows(GroupStateException.class, () -> service.updateGroup(7L, new UpdateGroupRequest()));
        assertThrows(GroupStateException.class, () -> service.addMember(7L, request));
        assertThrows(GroupStateException.class, () -> service.removeMember(7L, 2L));
        group.setOwner(other);
        assertThrows(GroupStateException.class, () -> service.leaveGroup(7L));
        verify(members, never()).save(any());
    }
}
