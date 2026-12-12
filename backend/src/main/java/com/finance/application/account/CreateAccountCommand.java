package com.finance.application.account;

import com.finance.domain.account.AccountType;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Application-layer input, distinct from the HTTP request DTO - mapped by infrastructure.web.account.AccountController.
 * currentBalance is what the account holds today (for a credit card: what is owed today) and balanceAsOf the date it was true,
 * today when left out; creditLimit applies to credit cards only. All three are optional: an account can be added without them.
 */
public record CreateAccountCommand(
        String name, AccountType accountType, String institutionName, String last4, String currency,
        BigDecimal currentBalance, LocalDate balanceAsOf, BigDecimal creditLimit) {

    public CreateAccountCommand(String name, AccountType accountType, String institutionName, String last4, String currency) {
        this(name, accountType, institutionName, last4, currency, null, null, null);
    }
}
