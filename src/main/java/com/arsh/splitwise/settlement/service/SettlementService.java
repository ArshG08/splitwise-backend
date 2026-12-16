package com.arsh.splitwise.settlement.service;

import com.arsh.splitwise.auth.security.CustomUserDetails;
import com.arsh.splitwise.common.exception.InvalidSettlementException;
import com.arsh.splitwise.common.exception.NotActiveGroupMemberException;
import com.arsh.splitwise.common.exception.ResourceNotFoundException;
import com.arsh.splitwise.groups.entity.Group;
import com.arsh.splitwise.groups.entity.GroupMember;
import com.arsh.splitwise.groups.enums.GroupMemberStatus;
import com.arsh.splitwise.groups.repository.GroupMemberRepository;
import com.arsh.splitwise.groups.repository.GroupRepository;
import com.arsh.splitwise.settlement.dto.CreateSettlementRequest;
import com.arsh.splitwise.settlement.dto.SettlementResponse;
import com.arsh.splitwise.settlement.entity.Settlement;
import com.arsh.splitwise.settlement.repository.SettlementRepository;
import com.arsh.splitwise.user.entity.User;
import com.arsh.splitwise.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class SettlementService {

    private final SettlementRepository settlementRepository;
    private final GroupRepository groupRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final UserRepository userRepository;

    @Transactional
    public SettlementResponse createSettlement(Long groupId, CreateSettlementRequest request) {

        User currentUser = getCurrentUser();

        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));

        requireActiveMembership(group, currentUser,
                "User is not an active member of this group");

        if (request.getReceiverId().equals(currentUser.getId())) {
            throw new InvalidSettlementException("Payer and receiver cannot be the same user");
        }

        User receiver = userRepository.findById(request.getReceiverId())
                .orElseThrow(() -> new ResourceNotFoundException("Receiver not found"));

        requireActiveMembership(group, receiver,
                "Receiver is not an active member of this group");

        Settlement settlement = Settlement.builder()
                .group(group)
                .payer(currentUser)
                .receiver(receiver)
                .amount(request.getAmount())
                .description(request.getDescription())
                .createdBy(currentUser)
                .build();

        Settlement savedSettlement = settlementRepository.save(settlement);

        return buildSettlementResponse(savedSettlement);
    }

    @Transactional(readOnly = true)
    public List<SettlementResponse> getGroupSettlements(Long groupId) {

        User currentUser = getCurrentUser();

        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));

        requireActiveMembership(group, currentUser,
                "User is not an active member of this group");

        return settlementRepository.findByGroupOrderByCreatedAtDesc(group).stream()
                .map(this::buildSettlementResponse)
                .toList();
    }

    // ----- helpers -----

    private User getCurrentUser() {
        Authentication authentication =
                SecurityContextHolder.getContext().getAuthentication();

        CustomUserDetails userDetails =
                (CustomUserDetails) authentication.getPrincipal();

        return userDetails.getUser();
    }

    private GroupMember requireActiveMembership(Group group, User user, String errorMessage) {

        GroupMember membership = groupMemberRepository.findByGroupAndUser(group, user)
                .orElseThrow(() -> new NotActiveGroupMemberException(errorMessage));

        if (membership.getStatus() != GroupMemberStatus.ACTIVE) {
            throw new NotActiveGroupMemberException(errorMessage);
        }

        return membership;
    }

    private SettlementResponse buildSettlementResponse(Settlement settlement) {

        return SettlementResponse.builder()
                .id(settlement.getId())
                .groupId(settlement.getGroup().getId())
                .payerId(settlement.getPayer().getId())
                .payerName(settlement.getPayer().getName())
                .payerEmail(settlement.getPayer().getEmail())
                .receiverId(settlement.getReceiver().getId())
                .receiverName(settlement.getReceiver().getName())
                .receiverEmail(settlement.getReceiver().getEmail())
                .amount(settlement.getAmount())
                .description(settlement.getDescription())
                .createdAt(settlement.getCreatedAt())
                .build();
    }
}