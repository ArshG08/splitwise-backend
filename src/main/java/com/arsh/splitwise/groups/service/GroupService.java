package com.arsh.splitwise.groups.service;

import com.arsh.splitwise.auth.security.CustomUserDetails;
import com.arsh.splitwise.balance.service.BalanceService;
import com.arsh.splitwise.common.exception.GroupStateException;
import com.arsh.splitwise.common.exception.DuplicateMembershipException;
import com.arsh.splitwise.common.exception.NotActiveGroupMemberException;
import com.arsh.splitwise.common.exception.ResourceNotFoundException;
import com.arsh.splitwise.groups.dto.AddMemberRequest;
import com.arsh.splitwise.groups.dto.UpdateGroupRequest;
import com.arsh.splitwise.groups.dto.CreateGroupRequest;
import com.arsh.splitwise.groups.dto.GroupMemberResponse;
import com.arsh.splitwise.groups.dto.GroupResponse;
import com.arsh.splitwise.groups.entity.Group;
import com.arsh.splitwise.groups.entity.GroupMember;
import com.arsh.splitwise.groups.enums.GroupMemberStatus;
import com.arsh.splitwise.groups.enums.GroupRole;
import com.arsh.splitwise.groups.repository.GroupMemberRepository;
import com.arsh.splitwise.groups.repository.GroupRepository;
import com.arsh.splitwise.user.entity.User;
import com.arsh.splitwise.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class GroupService {

    private final GroupRepository groupRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final UserRepository userRepository;
    private final BalanceService balanceService;

    @Transactional
    public GroupResponse createGroup(CreateGroupRequest request) {

        // Step 1: Get the currently logged-in user
        Authentication authentication =
                SecurityContextHolder.getContext().getAuthentication();

        CustomUserDetails userDetails =
                (CustomUserDetails) authentication.getPrincipal();

        User currentUser = userDetails.getUser();

        // Step 2: Create Group
        Group group = Group.builder()
                .name(request.getName())
                .description(request.getDescription())
                .owner(currentUser)
                .build();


        // Step 3: Save Group
        Group savedGroup = groupRepository.save(group);

        // Step 4: Create OWNER membership
        GroupMember ownerMembership = GroupMember.builder()
                .group(savedGroup)
                .user(currentUser)
                .role(GroupRole.OWNER)
                .status(GroupMemberStatus.ACTIVE)
                .build();

        // Step 5: Save membership
        groupMemberRepository.save(ownerMembership);

        return buildGroupResponse(savedGroup);
    }

    private GroupResponse buildGroupResponse(Group group) {
        return GroupResponse.builder()
                .id(group.getId())
                .name(group.getName())
                .description(group.getDescription())
                .archived(group.isArchived())
                .build();
    }

    @Transactional(readOnly = true)
    public List<GroupResponse> getMyGroups() {

        Authentication authentication =
                SecurityContextHolder.getContext().getAuthentication();

        CustomUserDetails userDetails =
                (CustomUserDetails) authentication.getPrincipal();

        User currentUser = userDetails.getUser();

        List<GroupMember> memberships =
                groupMemberRepository.findByUser(currentUser);

        return memberships.stream()
                .filter(member -> member.getStatus() == GroupMemberStatus.ACTIVE)
                .map(GroupMember::getGroup)
                .map(this::buildGroupResponse)
                .toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public GroupResponse updateGroup(Long groupId, UpdateGroupRequest request) {
        Group group = lockOwnedGroup(groupId);
        group.requireWritable();
        if (request.getName() != null) {
            group.setName(request.getName().strip());
        }
        if (request.getDescription() != null) {
            group.setDescription(request.getDescription());
        }
        return buildGroupResponse(group);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public GroupResponse archiveGroup(Long groupId) {
        Group group = lockOwnedGroup(groupId);
        group.requireWritable();
        boolean outstanding = balanceService.computeGroupBalances(group).values().stream()
                .anyMatch(balance -> balance.signum() != 0);
        if (outstanding) {
            throw new GroupStateException("All balances must be settled before archiving");
        }
        group.setArchived(true);
        return buildGroupResponse(group);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public GroupResponse restoreGroup(Long groupId) {
        Group group = lockOwnedGroup(groupId);
        if (!group.isArchived()) {
            throw new GroupStateException("Group is not archived");
        }
        group.setArchived(false);
        return buildGroupResponse(group);
    }

    private Group lockOwnedGroup(Long groupId) {
        CustomUserDetails principal = (CustomUserDetails) SecurityContextHolder.getContext()
                .getAuthentication().getPrincipal();
        Group group = groupRepository.findByIdForUpdate(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        requireActiveOwner(group, principal.getUser());
        return group;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void addMember(Long groupId, AddMemberRequest request) {
        Group group = lockOwnedGroup(groupId);
        group.requireWritable();

        User userToAdd = userRepository.findByEmail(request.getEmail())
                .orElseThrow(() ->
                        new ResourceNotFoundException("User not found"));

        GroupMember membership = groupMemberRepository.findByGroupAndUser(group, userToAdd)
                .orElseGet(() -> GroupMember.builder().group(group).user(userToAdd).build());

        if (membership.getStatus() == GroupMemberStatus.ACTIVE) {
            throw new DuplicateMembershipException("User is already an active member of this group");
        }

        // Reuse historical memberships without restoring previous privileges.
        membership.setRole(GroupRole.MEMBER);
        membership.setStatus(GroupMemberStatus.ACTIVE);
        groupMemberRepository.save(membership);
    }

    @Transactional(readOnly = true)
    public List<GroupMemberResponse> getGroupMembers(Long groupId) {

        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));

        CustomUserDetails principal = (CustomUserDetails) SecurityContextHolder.getContext()
                .getAuthentication().getPrincipal();
        requireActiveMembership(group, principal.getUser());

        List<GroupMember> members =
                groupMemberRepository.findByGroup(group);

        return members.stream()
                .filter(member -> member.getStatus() == GroupMemberStatus.ACTIVE)
                .map(member -> GroupMemberResponse.builder()
                        .userId(member.getUser().getId())
                        .name(member.getUser().getName())
                        .email(member.getUser().getEmail())
                        .role(member.getRole())
                        .status(member.getStatus())
                        .build())
                .toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void removeMember(Long groupId, Long userId) {

        Group group = lockOwnedGroup(groupId);
        group.requireWritable();

        User userToRemove = userRepository.findById(userId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("User not found"));

        // Owner cannot remove themselves
        if (userToRemove.getId().equals(group.getOwner().getId())) {
            throw new AccessDeniedException(
                    "Owner cannot be removed from the group"
            );
        }

        // Only active members can be removed
        GroupMember membership = requireActiveMembership(group, userToRemove);

        membership.setStatus(GroupMemberStatus.REMOVED);

        groupMemberRepository.save(membership);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void leaveGroup(Long groupId) {

        // 1. Get logged-in user
        Authentication authentication =
                SecurityContextHolder.getContext().getAuthentication();

        CustomUserDetails userDetails =
                (CustomUserDetails) authentication.getPrincipal();

        User currentUser = userDetails.getUser();

        // 2. Lock the group before reading memberships
        Group group = groupRepository.findByIdForUpdate(groupId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Group not found"));

        // 3. Owner cannot leave
        if (group.getOwner().getId().equals(currentUser.getId())) {
            throw new AccessDeniedException(
                    "Owner cannot leave the group"
            );
        }

        // 4. Find current user's membership
        GroupMember membership = requireActiveMembership(group, currentUser);
        group.requireWritable();

        // 5. Soft delete by marking as LEFT
        membership.setStatus(GroupMemberStatus.LEFT);

        // 6. Save
        groupMemberRepository.save(membership);
    }

    private void requireActiveOwner(Group group, User user) {
        GroupMember membership = requireActiveMembership(group, user);
        if (!group.getOwner().getId().equals(user.getId()) || membership.getRole() != GroupRole.OWNER) {
            throw new AccessDeniedException("Only the group owner can manage this group");
        }
    }

    private GroupMember requireActiveMembership(Group group, User user) {
        return groupMemberRepository.findByGroupAndUser(group, user)
                .filter(member -> member.getStatus() == GroupMemberStatus.ACTIVE)
                .orElseThrow(() -> new NotActiveGroupMemberException("User is not an active member of this group"));
    }
}
