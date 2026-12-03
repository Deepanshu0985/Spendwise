package com.finance.balance;

import com.finance.domain.account.Account;
import com.finance.domain.account.AccountType;
import com.finance.domain.balance.AccountBalanceCalculator;
import com.finance.domain.balance.AccountBalanceCalculator.MonthFigures;
import com.finance.domain.balance.DayFlow;
import com.finance.domain.transaction.TransactionType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every balance rule as plain arithmetic. The worked example: a bank account that held 10,000 on 15 October; a card that owed
 * 4,000 on the same day.
 */
class AccountBalanceCalculatorTest {

    private static final LocalDate ANCHOR = LocalDate.of(2026, 10, 15);
    private final UUID userId = UUID.randomUUID();

    private Account bank(String openingBalance) {
        Account account = new Account(userId, "Salary account", AccountType.BANK, null, null, "INR");
        if (openingBalance != null) {
            account.setBalance(new BigDecimal(openingBalance), ANCHOR);
        }
        return account;
    }

    private Account card(String owed, String limit) {
        Account account = new Account(userId, "Travel card", AccountType.CREDIT_CARD, null, null, "INR");
        account.setBalance(new BigDecimal(owed), ANCHOR);
        if (limit != null) {
            account.setCreditLimit(new BigDecimal(limit));
        }
        return account;
    }

    private static DayFlow flow(Account account, String date, TransactionType type, String total) {
        return new DayFlow(account.getId(), LocalDate.parse(date), type, new BigDecimal(total));
    }

    private static BigDecimal at(String value) {
        return new BigDecimal(value);
    }

    @Test
    void anAccountWithoutAnAnchorHasNoBalance() {
        Account account = bank(null);
        assertThat(AccountBalanceCalculator.balanceAtEndOf(account, ANCHOR, List.of())).isNull();
        MonthFigures month = AccountBalanceCalculator.month(account, YearMonth.of(2026, 10), List.of(flow(account, "2026-10-20", TransactionType.EXPENSE, "300")));
        assertThat(month.closing()).isNull();
        assertThat(month.opening()).isNull();
        assertThat(month.moneyOut()).as("the flows are still reported").isEqualByComparingTo("300");
    }

    @Test
    void transactionsOnOrBeforeTheAnchorDateAreAlreadyInsideIt() {
        Account account = bank("10000");
        List<DayFlow> flows = List.of(
                flow(account, "2026-10-14", TransactionType.EXPENSE, "500"),
                flow(account, "2026-10-15", TransactionType.EXPENSE, "700"));
        assertThat(AccountBalanceCalculator.balanceAtEndOf(account, ANCHOR, flows)).isEqualByComparingTo("10000");
    }

    @Test
    void laterTransactionsMoveABankBalanceByTheirSide() {
        Account account = bank("10000");
        List<DayFlow> flows = List.of(
                flow(account, "2026-10-16", TransactionType.EXPENSE, "500"),
                flow(account, "2026-10-17", TransactionType.INCOME, "2000"),
                flow(account, "2026-10-18", TransactionType.TRANSFER_OUT, "1500"),
                flow(account, "2026-10-19", TransactionType.CARD_PAYMENT_OUT, "300"),
                flow(account, "2026-10-20", TransactionType.REFUND, "50"),
                flow(account, "2026-10-21", TransactionType.CASH_WITHDRAWAL, "100"),
                flow(account, "2026-10-22", TransactionType.FEE_CHARGED, "20"),
                flow(account, "2026-10-23", TransactionType.INTEREST_EARNED, "10"));
        // 10000 - 500 + 2000 - 1500 - 300 + 50 - 100 - 20 + 10
        assertThat(AccountBalanceCalculator.balanceAtEndOf(account, LocalDate.of(2026, 10, 31), flows)).isEqualByComparingTo("9640");
        assertThat(AccountBalanceCalculator.balanceAtEndOf(account, LocalDate.of(2026, 10, 17), flows)).as("only what is dated by then").isEqualByComparingTo("11500");
    }

    @Test
    void aCardsBalanceIsWhatIsOwedSoSpendingRaisesItAndPaymentsLowerIt() {
        Account account = card("4000", "50000");
        List<DayFlow> flows = List.of(
                flow(account, "2026-10-16", TransactionType.EXPENSE, "1200"),
                flow(account, "2026-10-17", TransactionType.INTEREST_CHARGED, "80"),
                flow(account, "2026-10-18", TransactionType.CARD_PAYMENT_IN, "3000"),
                flow(account, "2026-10-19", TransactionType.REFUND, "200"));
        // 4000 + 1200 + 80 - 3000 - 200
        assertThat(AccountBalanceCalculator.balanceAtEndOf(account, LocalDate.of(2026, 10, 31), flows)).isEqualByComparingTo("2080");
    }

    @Test
    void earlierDatesAreWorkedOutBackwardsFromTheSameAnchor() {
        Account account = bank("10000");
        List<DayFlow> flows = List.of(
                flow(account, "2026-10-01", TransactionType.INCOME, "5000"),
                flow(account, "2026-10-10", TransactionType.EXPENSE, "800"),
                flow(account, "2026-10-15", TransactionType.EXPENSE, "200"), // on the anchor date: inside the anchor, so undone going back
                flow(account, "2026-10-16", TransactionType.EXPENSE, "999")); // after it: irrelevant to the past
        // end of 9 Oct = anchor - (10 Oct..15 Oct effects) = 10000 - (-800 - 200) = 11000
        assertThat(AccountBalanceCalculator.balanceAtEndOf(account, LocalDate.of(2026, 10, 9), flows)).isEqualByComparingTo("11000");
        // end of 30 Sep = 11000 - 5000
        assertThat(AccountBalanceCalculator.balanceAtEndOf(account, LocalDate.of(2026, 9, 30), flows)).isEqualByComparingTo("6000");
    }

    @Test
    void goingBackwardThenForwardAgreesAtTheAnchor() {
        Account account = bank("10000");
        List<DayFlow> flows = List.of(flow(account, "2026-10-10", TransactionType.EXPENSE, "800"), flow(account, "2026-10-20", TransactionType.INCOME, "300"));
        assertThat(AccountBalanceCalculator.balanceAtEndOf(account, ANCHOR, flows)).isEqualByComparingTo("10000");
        assertThat(AccountBalanceCalculator.balanceAtEndOf(account, LocalDate.of(2026, 10, 14), flows)).as("nothing falls between the 14th and the anchor").isEqualByComparingTo("10000");
        assertThat(AccountBalanceCalculator.balanceAtEndOf(account, LocalDate.of(2026, 10, 9), flows)).as("before the 800 was spent").isEqualByComparingTo("10800");
        assertThat(AccountBalanceCalculator.balanceAtEndOf(account, LocalDate.of(2026, 10, 25), flows)).isEqualByComparingTo("10300");
    }

    @Test
    void anotherAccountsAndUnknownTypeFlowsAreIgnored() {
        Account account = bank("10000");
        Account other = bank("0");
        List<DayFlow> flows = List.of(
                flow(other, "2026-10-20", TransactionType.EXPENSE, "5000"),
                new DayFlow(account.getId(), LocalDate.of(2026, 10, 20), TransactionType.UNKNOWN, new BigDecimal("777")));
        assertThat(AccountBalanceCalculator.balanceAtEndOf(account, LocalDate.of(2026, 10, 31), flows)).isEqualByComparingTo("10000");
    }

    @Test
    void aMonthReportsInOutSpentAndTheBalancesAtItsEdges() {
        Account account = bank("10000");
        List<DayFlow> flows = new ArrayList<>(List.of(
                flow(account, "2026-10-16", TransactionType.EXPENSE, "500"),
                flow(account, "2026-10-17", TransactionType.INCOME, "2000"),
                flow(account, "2026-10-18", TransactionType.TRANSFER_OUT, "1500"),
                flow(account, "2026-10-20", TransactionType.REFUND, "50"),
                flow(account, "2026-10-05", TransactionType.EXPENSE, "300"), // before the anchor, same month
                flow(account, "2026-09-12", TransactionType.EXPENSE, "900")));
        MonthFigures october = AccountBalanceCalculator.month(account, YearMonth.of(2026, 10), flows);
        assertThat(october.moneyIn()).isEqualByComparingTo("2050");
        assertThat(october.moneyOut()).isEqualByComparingTo("2300");
        assertThat(october.spent()).as("expenses less refunds; transfers and income are not spending").isEqualByComparingTo("750");
        // closing = 10000 - 500 + 2000 - 1500 + 50 = 10050; opening (end of 30 Sep) = 10000 - (the 5 Oct expense: -300) = 10300
        assertThat(october.closing()).isEqualByComparingTo("10050");
        assertThat(october.opening()).isEqualByComparingTo("10300");
        // a month's closing is the next month's opening
        MonthFigures november = AccountBalanceCalculator.month(account, YearMonth.of(2026, 11), flows);
        assertThat(november.opening()).isEqualByComparingTo(october.closing());
        MonthFigures september = AccountBalanceCalculator.month(account, YearMonth.of(2026, 9), flows);
        assertThat(september.closing()).isEqualByComparingTo(october.opening());
        assertThat(september.opening()).as("end of August = 10300 + 900").isEqualByComparingTo("11200");
    }

    @Test
    void aCardMonthCountsPaymentsSeparatelyFromSpending() {
        Account account = card("4000", "50000");
        List<DayFlow> flows = List.of(
                flow(account, "2026-10-16", TransactionType.EXPENSE, "1200"),
                flow(account, "2026-10-18", TransactionType.CARD_PAYMENT_IN, "3000"));
        MonthFigures october = AccountBalanceCalculator.month(account, YearMonth.of(2026, 10), flows);
        assertThat(october.spent()).isEqualByComparingTo("1200");
        assertThat(october.cardPayments()).isEqualByComparingTo("3000");
        assertThat(october.closing()).as("owed: 4000 + 1200 - 3000").isEqualByComparingTo("2200");
        assertThat(october.opening()).isEqualByComparingTo("4000");
    }

    @Test
    void utilisationIsTheShareOfTheLimitOwedAndNeverNegative() {
        assertThat(AccountBalanceCalculator.utilizationPercent(at("25000"), at("100000"))).isEqualByComparingTo("25.0");
        assertThat(AccountBalanceCalculator.utilizationPercent(at("33333"), at("100000"))).isEqualByComparingTo("33.3");
        assertThat(AccountBalanceCalculator.utilizationPercent(at("120000"), at("100000"))).as("over the limit").isEqualByComparingTo("120.0");
        assertThat(AccountBalanceCalculator.utilizationPercent(at("-500"), at("100000"))).as("an overpaid card uses none").isEqualByComparingTo("0.0");
        assertThat(AccountBalanceCalculator.utilizationPercent(at("500"), null)).isNull();
        assertThat(AccountBalanceCalculator.utilizationPercent(null, at("100000"))).isNull();
    }
}
