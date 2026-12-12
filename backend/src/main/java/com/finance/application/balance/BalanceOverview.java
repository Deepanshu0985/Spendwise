package com.finance.application.balance;

import com.finance.domain.account.AccountType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

/**
 * One month of every account's money, as the Balances tab shows it. Every figure is computed in code from the person's own
 * balances and transactions (AccountBalanceCalculator); nothing here is written by a model. Amounts are in each account's own
 * currency; totals are per currency, never added across currencies.
 */
public record BalanceOverview(YearMonth month, List<AccountView> accounts, List<CurrencyTotals> totals, List<Highlight> highlights) {

    /**
     * hasBalance false means no balance was ever entered: the balance fields are null but the month's flows are still shown.
     * For a credit card the balance fields are the amount OWED. availableCredit and utilizationPercent need a limit and a balance.
     */
    public record AccountView(
            UUID id,
            String name,
            AccountType accountType,
            String institutionName,
            String last4,
            String currency,
            boolean hasBalance,
            LocalDate balanceAsOf,
            BigDecimal currentBalance,
            BigDecimal opening,
            BigDecimal closing,
            BigDecimal moneyIn,
            BigDecimal moneyOut,
            BigDecimal spent,
            BigDecimal cardPayments,
            BigDecimal creditLimit,
            BigDecimal availableCredit,
            BigDecimal utilizationPercent,
            List<MonthPoint> trend) {
    }

    /** One month of the small history shown under an account: what was spent and where the balance ended (null if no balance). */
    public record MonthPoint(YearMonth month, BigDecimal spent, BigDecimal closing) {
    }

    public record CurrencyTotals(
            String currency,
            BigDecimal inAccounts,
            BigDecimal cardOwed,
            BigDecimal netPosition,
            BigDecimal totalLimit,
            BigDecimal utilizationPercent,
            BigDecimal spent,
            int accountsWithoutBalance) {
    }

    /**
     * Something worth a look, as data: the screen words it. kind is one of CARD_OVER_LIMIT, CARD_NEAR_LIMIT, CARD_SPEND_UP,
     * BALANCE_DOWN, OVERDRAWN, SPEND_CONCENTRATION, NO_BALANCE; severity is ALERT, WARN or NOTE.
     */
    public record Highlight(
            String kind, String severity, UUID accountId, String accountName, String currency, BigDecimal amount, BigDecimal other,
            BigDecimal percent) {
    }

    /** What the Accounts list needs about one account today. */
    public record Standing(BigDecimal currentBalance, BigDecimal availableCredit, BigDecimal utilizationPercent) {
    }
}
