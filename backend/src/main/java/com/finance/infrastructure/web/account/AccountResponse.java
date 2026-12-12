package com.finance.infrastructure.web.account;

import com.finance.application.balance.BalanceOverview;
import com.finance.domain.account.Account;
import com.finance.domain.account.AccountType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * hasBalance false: no balance was entered, so currentBalance is null. For a credit card currentBalance is the amount OWED today,
 * and availableCredit and utilizationPercent need a credit limit too.
 */
public record AccountResponse(
        UUID id,
        String name,
        AccountType accountType,
        String institutionName,
        String last4,
        String currency,
        boolean active,
        boolean hasBalance,
        LocalDate balanceAsOf,
        BigDecimal currentBalance,
        BigDecimal creditLimit,
        BigDecimal availableCredit,
        BigDecimal utilizationPercent) {

    public static AccountResponse from(Account account) {
        return from(account, null);
    }

    public static AccountResponse from(Account account, BalanceOverview.Standing standing) {
        return new AccountResponse(
                account.getId(),
                account.getName(),
                account.getAccountType(),
                account.getInstitutionName(),
                account.getLast4(),
                account.getCurrency(),
                account.isActive(),
                account.hasBalance(),
                account.getBalanceAsOf(),
                standing == null ? null : standing.currentBalance(),
                account.getCreditLimit(),
                standing == null ? null : standing.availableCredit(),
                standing == null ? null : standing.utilizationPercent());
    }
}
