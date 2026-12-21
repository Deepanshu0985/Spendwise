package com.finance.statement;

import com.finance.domain.statement.ParsedStatement;
import com.finance.domain.statement.ParsedTransactionRow;
import com.finance.domain.statement.ParsedTransactionRow.DebitCredit;
import com.finance.infrastructure.pdf.UjjivanStatementParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The text below follows the layout of a real Ujjivan statement as PDFBox extracts it (the real file's wrapping,
 * Indian number grouping, repeated page header, details block between tables, and summary), with invented people,
 * numbers and amounts: the real one holds personal data and is never committed.
 */
class UjjivanStatementParserTest {

    private final UjjivanStatementParser parser = new UjjivanStatementParser();

    private static String sample() {
        try (var in = UjjivanStatementParserTest.class.getResourceAsStream("/statements/samples/UJJIVAN.txt")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void matchesTheRealLayoutEvenThoughTheBankNameIsNotInTheText() {
        // The real extraction never contains the word "Ujjivan" (logo and footer are images); only the IFSC says whose it is.
        String withoutTheName = sample().replaceAll("(?i)ujjivan", "Other");
        assertThat(withoutTheName.toUpperCase()).doesNotContain("UJJIVAN");
        assertThat(parser.matches(withoutTheName)).isTrue();
    }

    @Test
    void doesNotMatchOtherBanksOrAStatementThatOnlyMentionsUjjivan() {
        assertThat(parser.matches("HDFC BANK\nStatement")).isFalse();
        // Paytm's passbook labels a row's linked account with the bank's name but has no Ujjivan layout.
        assertThat(parser.matches("""
                Paytm Statement for
                Ujjivan Small
                Finance
                Bank - 82
                - Rs.110
                """)).isFalse();
        // The name is there but there is no Ujjivan table.
        assertThat(parser.matches("Ujjivan Small Finance Bank\n15-09-2026 REF001 AMAZON 1200.00 0.00 8800.00")).isFalse();
    }

    @Test
    void parsesEveryRowAndTheTotalsMatchTheStatementsOwnSummary() {
        ParsedStatement result = parser.parse(sample());

        List<ParsedTransactionRow> rows = result.rows();
        assertThat(rows).hasSize(6);
        BigDecimal debits = rows.stream().filter(r -> r.debitCredit() == DebitCredit.DEBIT)
                .map(ParsedTransactionRow::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal credits = rows.stream().filter(r -> r.debitCredit() == DebitCredit.CREDIT)
                .map(ParsedTransactionRow::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        // "Opening 20,000.00  Dr 4  Cr 2  Debits 50,850.00  Credits 88,500.00  Closing 57,650.00"
        assertThat(rows.stream().filter(r -> r.debitCredit() == DebitCredit.DEBIT).count()).isEqualTo(4);
        assertThat(rows.stream().filter(r -> r.debitCredit() == DebitCredit.CREDIT).count()).isEqualTo(2);
        assertThat(debits).isEqualByComparingTo("50850.00");
        assertThat(credits).isEqualByComparingTo("88500.00");
        assertThat(rows.get(rows.size() - 1).balance()).isEqualByComparingTo("57650.00");
    }

    @Test
    void readsIndianGroupingAndTheSingleAmountColumn() {
        ParsedTransactionRow lakhCredit = parser.parse(sample()).rows().get(2);

        assertThat(lakhCredit.transactionDate()).isEqualTo(LocalDate.of(2026, 9, 2));
        assertThat(lakhCredit.amount()).isEqualByComparingTo("85000.00");
        assertThat(lakhCredit.balance()).isEqualByComparingTo("107250.00");
        assertThat(lakhCredit.debitCredit()).isEqualTo(DebitCredit.CREDIT);
    }

    @Test
    void directionComesFromTheRunningBalanceStartingAtTheOpeningBalance() {
        List<ParsedTransactionRow> rows = parser.parse(sample()).rows();

        // The first row is only decidable against the opening balance (20,000.00 -> 18,750.00).
        assertThat(rows.get(0).debitCredit()).isEqualTo(DebitCredit.DEBIT);
        assertThat(rows.get(1).debitCredit()).isEqualTo(DebitCredit.CREDIT);
        assertThat(rows.get(4).debitCredit()).isEqualTo(DebitCredit.DEBIT);
    }

    @Test
    void directionFallsBackToTheNarrationMarkerWhenThereIsNoSummaryToStartFrom() {
        String withoutSummary = """
                Tran Date Value Date Particular Debit Credit Balance Amount
                01-09-2026 01-09-2026 UPI/DR/100000000001/SHOP
                /UTIB/shop/Sent
                500.00 9,500.00
                02-09-2026 02-09-2026 UPI/CR/100000000002/FRIEND
                /UTIB/friend/UPI
                700.00 10,200.00
                UJVN0000001
                """;

        List<ParsedTransactionRow> rows = parser.parse(withoutSummary).rows();

        assertThat(rows.get(0).debitCredit()).isEqualTo(DebitCredit.DEBIT);
        assertThat(rows.get(1).debitCredit()).isEqualTo(DebitCredit.CREDIT);
    }

    @Test
    void rejoinsWrappedNarrationAtTheRightPlaces() {
        List<ParsedTransactionRow> rows = parser.parse(sample()).rows();

        // Wrapped mid-name at a space ("TEST SHOP" + "P/UTIB"): short first line, so a space is restored.
        assertThat(rows.get(0).rawDescription()).isEqualTo("UPI/DR/100000000001/TEST SHOP P/UTIB/testshop.pay/UPIIn");
        // Next field starts with a slash: nothing is inserted.
        assertThat(rows.get(1).rawDescription()).isEqualTo("UPI/CR/100000000002/ASHA TEST/IBKL/4000000001/UPI");
        // Cut mid-token on a full-width line ("TEST" + "USER" here is two words, but the line is short).
        assertThat(rows.get(2).rawDescription()).isEqualTo("UPI/CR/100000000003/TEST USER/BARB/9000000001/NA");
        assertThat(rows.get(4).rawDescription()).isEqualTo("NACH_DR/TESTFINANCELTD/ON 20260904");
    }

    @Test
    void aFullWidthLineIsJoinedWithoutASpace() {
        String text = """
                Tran Date Value Date Particular Debit Credit Balance Amount
                01-09-2026 01-09-2026 UPI/DR/100000000009/SAMPLEPAY/AIRP/sample
                age.p/UPIIn
                700.80 9,299.20
                UJVN0000001
                """;

        assertThat(parser.parse(text).rows().get(0).rawDescription())
                .isEqualTo("UPI/DR/100000000009/SAMPLEPAY/AIRP/sampleage.p/UPIIn");
    }

    @Test
    void aSingleLineRowIsParsedToo() {
        ParsedTransactionRow row = parser.parse(sample()).rows().get(5);

        assertThat(row.rawDescription()).isEqualTo("NACH_DR/TEST BANK CFD/ON 20260915");
        assertThat(row.amount()).isEqualByComparingTo("11200.00");
        assertThat(row.debitCredit()).isEqualTo(DebitCredit.DEBIT);
    }

    @Test
    void carriesTheUpiReferenceSoTheSamePaymentMatchesInAnotherStatement() {
        List<ParsedTransactionRow> rows = parser.parse(sample()).rows();

        assertThat(rows.get(0).reference()).isEqualTo("100000000001");
        assertThat(rows.get(4).reference()).isNull(); // NACH has none
    }

    @Test
    void takesThePeriodFromTheStatementHeader() {
        ParsedStatement result = parser.parse(sample());

        assertThat(result.periodStart()).isEqualTo(LocalDate.of(2026, 9, 1));
        assertThat(result.periodEnd()).isEqualTo(LocalDate.of(2026, 9, 15));
        assertThat(result.detectedBank()).isEqualTo("UJJIVAN");
    }

    @Test
    void ignoresTheRepeatedPageHeaderAndTheDetailsBlockBetweenPages() {
        // The sample already has the details and summary around the table; a second page repeats the header.
        String twoPages = """
                Tran Date Value Date Particular Debit Credit Balance Amount
                01-09-2026 01-09-2026 UPI/DR/100000000001/SHOP
                /UTIB/shop/Sent
                500.00 9,500.00
                Name
                Account Open Date
                15-10-2022
                IFSC Code
                UJVN0000001
                Tran Date Value Date Particular Debit Credit Balance Amount
                02-09-2026 02-09-2026 UPI/DR/100000000002/CAFE
                /UTIB/cafe/Sent
                100.00 9,400.00
                Opening Balance Dr Count Cr Count Debits Credits Closing Balance
                10,000.00 2 0 600.00 0.00 9,400.00
                """;

        List<ParsedTransactionRow> rows = parser.parse(twoPages).rows();

        assertThat(rows).hasSize(2);
        assertThat(rows.get(1).amount()).isEqualByComparingTo("100.00");
        assertThat(rows.get(1).debitCredit()).isEqualTo(DebitCredit.DEBIT);
    }
}
