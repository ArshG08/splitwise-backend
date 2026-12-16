package com.arsh.splitwise.balance.dto;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;

@Getter
@Builder
public class BalanceResponse {

    private Long userId;
    private String name;
    private String email;

    // Positive => this user should receive money.
    // Negative => this user owes money.
    private BigDecimal balance;
}