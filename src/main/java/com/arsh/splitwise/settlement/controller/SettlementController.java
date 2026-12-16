package com.arsh.splitwise.settlement.controller;

import com.arsh.splitwise.settlement.dto.CreateSettlementRequest;
import com.arsh.splitwise.settlement.dto.SettlementResponse;
import com.arsh.splitwise.settlement.dto.SettlementSuggestionResponse;
import com.arsh.splitwise.settlement.service.DebtSimplificationService;
import com.arsh.splitwise.settlement.service.SettlementService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/groups/{groupId}")
@RequiredArgsConstructor
public class SettlementController {

    private final SettlementService settlementService;
    private final DebtSimplificationService debtSimplificationService;

    @GetMapping("/settlements")
    public List<SettlementResponse> getGroupSettlements(@PathVariable Long groupId) {
        return settlementService.getGroupSettlements(groupId);
    }

    @GetMapping("/settlements/suggestions")
    public ResponseEntity<List<SettlementSuggestionResponse>> getSettlementSuggestions(
            @PathVariable Long groupId) {
        return ResponseEntity.ok(debtSimplificationService.getSettlementSuggestions(groupId));
    }

    @PostMapping("/settlements")
    @ResponseStatus(HttpStatus.CREATED)
    public SettlementResponse createSettlement(
            @PathVariable Long groupId,
            @Valid @RequestBody CreateSettlementRequest request) {

        return settlementService.createSettlement(groupId, request);
    }
}
