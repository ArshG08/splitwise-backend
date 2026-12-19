package com.arsh.splitwise.expense.enums;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum ExpenseCategory {
    FOOD,
    TRANSPORT,
    SHOPPING,
    ACCOMMODATION,
    ENTERTAINMENT,
    UTILITIES,
    HEALTHCARE,
    EDUCATION,
    OTHER;

    // Only accept category names, never numeric enum positions.
    @JsonCreator
    public static ExpenseCategory fromName(String name) {
        return valueOf(name);
    }
}
