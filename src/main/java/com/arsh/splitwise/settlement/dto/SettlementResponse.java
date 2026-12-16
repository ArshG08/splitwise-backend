package com.arsh.splitwise.settlement.dto;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
@Builder
public class SettlementResponse {

    private Long id;
    private Long groupId;

    private Long payerId;
    private String payerName;
    private String payerEmail;

    private Long receiverId;
    private String receiverName;
    private String receiverEmail;

    private BigDecimal amount;
    private String description;
    private LocalDateTime createdAt;
}