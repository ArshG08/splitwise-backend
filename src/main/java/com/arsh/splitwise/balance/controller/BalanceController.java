package com.arsh.splitwise.balance.controller;

import com.arsh.splitwise.balance.dto.BalanceResponse;
import com.arsh.splitwise.balance.service.BalanceService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/groups/{groupId}")
@RequiredArgsConstructor
public class BalanceController {

    private final BalanceService balanceService;

    @GetMapping("/balance")
    public BalanceResponse getMyBalance(@PathVariable Long groupId) {
        return balanceService.getMyBalance(groupId);
    }

    @GetMapping("/balances")
    public List<BalanceResponse> getGroupBalances(@PathVariable Long groupId) {
        return balanceService.getGroupBalances(groupId);
    }
}
