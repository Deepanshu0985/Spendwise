package com.finance.domain.balance;

import com.finance.domain.account.Account;
import com.finance.domain.transaction.TransactionType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/**
 * Balances, worked out from a person's own anchor and their transactions - pure arithmetic, no framework, so every rule is a
 * unit test.
 *
 * The anchor: the person says what the balance was on a date (Account.openingBalance / balanceAsOf). For a bank, cash or wallet
 * account that is money in it; for a credit card it is the amount OWED. A transaction dated on or before the anchor date is taken
 * to be inside that figure already; each one after it moves it. Going back in time uses the same flows in reverse, so every month
 * of history comes from the same anchor and correcting the anchor corrects them all.
 *
 * Direction comes from the transaction type alone (the same ledger-side mapping every other figure uses): on a bank account a
 * credit-side type adds and a debit-side type subtracts; on a card it is the other way round, because paying money into a card
 * reduces what is owed and spending on it increases it.
 */
public final class AccountBalanceCalculator {

    private AccountBalanceCalculator() {
    }

    /** What one transaction does to the stored figure: money in an account, or the amount owed on a card. */
    static BigDecimal effect(boolean card, TransactionType type, BigDecimal amount) {
        boolean debit = type.isDebitSide();
        boolean increases = card ? debit : !debit;
        return increases ? amount : amount.negate();
    }

    /** The balance at the end of a day, or null when the account has no anchor. Card: the amount owed. */
    public static BigDecimal balanceAtEndOf(Account account, LocalDate day, List<DayFlow> flows) {
        if (!account.hasBalance()) {
            return null;
        }
        LocalDate anchor = account.getBalanceAsOf();
        BigDecimal balance = account.getOpeningBalance();
        boolean card = account.isCreditCard();
        for (DayFlow flow : flows) {
            if (!flow.accountId().equals(account.getId()) || flow.type().isUnknown()) {
                continue;
            }
            BigDecimal effect = effect(card, flow.type(), flow.total());
            if (!day.isBefore(anchor)) {
                if (flow.date().isAfter(anchor) && !flow.date().isAfter(day)) {
                    balance = balance.add(effect);
                }
            } else if (flow.date().isAfter(day) && !flow.date().isAfter(anchor)) {
                balance = balance.subtract(effect);
            }
        }
        return balance;
    }

    /** What happened on one account in one calendar month. All amounts are in the account's own currency and are never negative. */
    public record MonthFigures(
            BigDecimal moneyIn, BigDecimal moneyOut, BigDecimal spent, BigDecimal cardPayments, BigDecimal opening, BigDecimal closing) {
    }

    public static MonthFigures month(Account account, YearMonth month, List<DayFlow> flows) {
        BigDecimal in = BigDecimal.ZERO;
        BigDecimal out = BigDecimal.ZERO;
        BigDecimal spent = BigDecimal.ZERO;
        BigDecimal payments = BigDecimal.ZERO;
        for (DayFlow flow : flows) {
            if (!flow.accountId().equals(account.getId()) || flow.type().isUnknown() || !YearMonth.from(flow.date()).equals(month)) {
                continue;
            }
            if (flow.type().isDebitSide()) {
                out = out.add(flow.total());
            } else {
                in = in.add(flow.total());
            }
            spent = spent.add(spentContribution(flow.type(), flow.total()));
            if (flow.type() == TransactionType.CARD_PAYMENT_IN) {
                payments = payments.add(flow.total());
            }
        }
        return new MonthFigures(
                in, out, spent, payments,
                balanceAtEndOf(account, month.atDay(1).minusDays(1), flows), balanceAtEndOf(account, month.atEndOfMonth(), flows));
    }

    /**
     * Spending as the dashboard counts it: expenses, fees and interest charged, less refunds. Transfers, card payments, cash
     * withdrawals and income are movements of money, not spending.
     */
    static BigDecimal spentContribution(TransactionType type, BigDecimal amount) {
        return switch (type) {
            case EXPENSE, FEE_CHARGED, INTEREST_CHARGED -> amount;
            case REFUND -> amount.negate();
            default -> BigDecimal.ZERO;
        };
    }

    /** Share of the limit in use, as a percentage with one decimal; null when there is no limit or nothing known about the balance. */
    public static BigDecimal utilizationPercent(BigDecimal owed, BigDecimal limit) {
        if (owed == null || limit == null || limit.signum() <= 0) {
            return null;
        }
        return owed.max(BigDecimal.ZERO).multiply(BigDecimal.valueOf(100)).divide(limit, 1, java.math.RoundingMode.HALF_UP);
    }

}
