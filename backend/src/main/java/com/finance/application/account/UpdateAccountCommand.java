package com.finance.application.account;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * accountType and currency are immutable after creation - changing either would
 * put existing transaction history and analytics in an inconsistent state.
 * currentBalance, when given, restates what the balance is (as of balanceAsOf, today when left out): every month is then worked out
 * from it. creditLimit, when given, replaces the limit; removeCreditLimit clears it. Left out, they stay as they were.
 */
public record UpdateAccountCommand(
        String name, String institutionName, String last4,
        BigDecimal currentBalance, LocalDate balanceAsOf, BigDecimal creditLimit, boolean removeCreditLimit) {

    public UpdateAccountCommand(String name, String institutionName, String last4) {
        this(name, institutionName, last4, null, null, null, false);
    }
}
