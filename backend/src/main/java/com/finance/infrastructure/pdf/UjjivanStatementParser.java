package com.finance.infrastructure.pdf;

import com.finance.domain.statement.ParsedStatement;
import com.finance.domain.statement.ParsedTransactionRow;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ujjivan Small Finance Bank's real statement (confirmed against an actual statement, not guessed). The
 * extracted text has these quirks, which is why this is not the generic six-column reader:
 * <ul>
 *   <li>The bank's name is never in the text (the logo and footer are images); the only own-bank signal is the
 *       IFSC code, {@code UJVN0xxxxxx}, in the account details.</li>
 *   <li>Every row starts with two dates (transaction, value) and the narration wraps over one to three lines,
 *       ending in the amount and the running balance - or all on one line when it is short:
 *       <pre>
 *       01-12-2026 01-12-2026 UPI/DR/100000000001/TEST SHOP
 *       P/UTIB/testshop.pay/UPIIn
 *       1,250.00 18,750.00
 *       </pre></li>
 *   <li>There is only one amount per row: the Debit and Credit columns are not marked in the text, so the side
 *       is worked out from the running balance, seeded from the "Opening Balance" in the statement's own summary,
 *       with the narration's own marker ({@code UPI/DR}, {@code UPI/CR}, {@code NACH_DR}) as a backup.</li>
 *   <li>Amounts use Indian grouping (1,07,250.00).</li>
 *   <li>The column header repeats on every page and the account details sit between two pages' tables; both are
 *       skipped because they do not begin with two dates.</li>
 * </ul>
 */
@Component
public class UjjivanStatementParser implements StatementParser {

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    private static final String AMOUNT = "\\d[\\d,]*\\.\\d{2}";

    private static final Pattern ROW_START = Pattern.compile("^(\\d{2}-\\d{2}-\\d{4})\\s+\\d{2}-\\d{2}-\\d{4}\\s*(.*)$");
    private static final Pattern AMOUNT_AND_BALANCE_TAIL = Pattern.compile("^(?:(.*\\S)\\s+)?(" + AMOUNT + ")\\s+(" + AMOUNT + ")$");
    private static final Pattern COLUMN_HEADER = Pattern.compile("Tran Date\\s+Value Date\\s+Particular", Pattern.CASE_INSENSITIVE);
    private static final Pattern IFSC = Pattern.compile("\\bUJVN0\\w{6}\\b");
    private static final Pattern PERIOD = Pattern.compile(
            "Statement Of Account from (\\d{2}-\\d{2}-\\d{4}) to (\\d{2}-\\d{2}-\\d{4})", Pattern.CASE_INSENSITIVE);
    // "20,000.00 4 2 50,850.00 88,500.00 57,650.00": opening balance, Dr count, Cr count, debits, credits, closing balance.
    private static final Pattern SUMMARY_LINE = Pattern.compile(
            "^(" + AMOUNT + ")\\s+\\d+\\s+\\d+\\s+" + AMOUNT + "\\s+" + AMOUNT + "\\s+" + AMOUNT + "$");

    // UPI/DR/<12-digit RRN>/NAME/BANK/handle/note, NACH_DR/PAYEE/ON yyyymmdd
    private static final Pattern DIRECTION_MARKER = Pattern.compile("^[A-Z]+(?:_(DR|CR)|/(DR|CR))/");
    // The RRN is globally unique, so it also matches the same payment in another account's statement (e.g. Paytm's "UPI Ref No").
    private static final Pattern UPI_REFERENCE = Pattern.compile("^UPI/(?:DR|CR)/(\\d{9,})/");

    // A wrapped line of this many characters or more filled the narration column, so the token continues on the next
    // line; a shorter one wrapped at a space ("TEST" + "USER" is "TEST USER"). Measured on the one real statement
    // seen: mid-token wraps were 38-40 characters, wraps at a space 24-29.
    private static final int FULL_LINE_LENGTH = 34;

    @Override
    public String bankName() {
        return "UJJIVAN";
    }

    @Override
    public String displayName() {
        return "Ujjivan Small Finance Bank";
    }

    @Override
    public int identityPosition(String extractedText) {
        String upper = extractedText.toUpperCase();
        int name = upper.indexOf("UJJIVAN");
        Matcher ifsc = IFSC.matcher(upper);
        int code = ifsc.find() ? ifsc.start() : -1;
        if (name < 0) {
            return code;
        }
        return code < 0 ? name : Math.min(name, code);
    }

    @Override
    public boolean matches(String extractedText) {
        // The name alone isn't enough: Paytm's own passbook labels a row's linked account "Ujjivan Small Finance
        // Bank" without being a Ujjivan statement. And on the real statement the name is not in the text at all.
        // So require Ujjivan's own column header and an actual two-date row, plus the bank's name or IFSC.
        String upper = extractedText.toUpperCase();
        boolean ownBank = upper.contains("UJJIVAN") || IFSC.matcher(upper).find();
        return ownBank
                && COLUMN_HEADER.matcher(extractedText).find()
                && extractedText.lines().anyMatch(line -> ROW_START.matcher(line.trim()).matches());
    }

    @Override
    public ParsedStatement parse(String extractedText) {
        List<ParsedTransactionRow> rows = new ArrayList<>();
        BigDecimal previousBalance = openingBalance(extractedText);

        LocalDate pendingDate = null;
        StringBuilder narration = new StringBuilder();
        String lastNarrationLine = null;

        for (String rawLine : extractedText.split("\\R")) {
            String line = rawLine.trim();
            if (line.isEmpty()) {
                continue;
            }

            String content = line;
            Matcher start = ROW_START.matcher(line);
            if (start.matches()) {
                // A new row begins; anything still pending never reached its amounts, so it is dropped rather than guessed.
                pendingDate = StatementParsingSupport.parseDate(start.group(1), DATE_FORMAT);
                narration.setLength(0);
                lastNarrationLine = null;
                content = start.group(2).trim();
            } else if (pendingDate == null) {
                continue; // header, account details, summary, footer
            }
            if (pendingDate == null || content.isEmpty()) {
                continue;
            }

            Matcher tail = AMOUNT_AND_BALANCE_TAIL.matcher(content);
            if (tail.matches()) {
                if (tail.group(1) != null) {
                    append(narration, lastNarrationLine, tail.group(1));
                }
                BigDecimal amount = StatementParsingSupport.parseAmount(tail.group(2));
                BigDecimal balance = StatementParsingSupport.parseAmount(tail.group(3));
                String description = narration.toString().trim();
                if (amount.signum() > 0 && !description.isEmpty()) {
                    Matcher reference = UPI_REFERENCE.matcher(description);
                    rows.add(new ParsedTransactionRow(
                            pendingDate, amount, direction(amount, balance, previousBalance, description), description,
                            reference.find() ? reference.group(1) : null, balance, "p1r" + (rows.size() + 1)));
                }
                previousBalance = balance;
                pendingDate = null;
            } else {
                append(narration, lastNarrationLine, content);
                lastNarrationLine = content;
            }
        }

        LocalDate periodStart = rows.stream().map(ParsedTransactionRow::transactionDate).min(Comparator.naturalOrder()).orElse(null);
        LocalDate periodEnd = rows.stream().map(ParsedTransactionRow::transactionDate).max(Comparator.naturalOrder()).orElse(null);
        Matcher period = PERIOD.matcher(extractedText);
        if (period.find()) {
            LocalDate from = StatementParsingSupport.parseDate(period.group(1), DATE_FORMAT);
            LocalDate to = StatementParsingSupport.parseDate(period.group(2), DATE_FORMAT);
            if (from != null && to != null && !to.isBefore(from)) {
                periodStart = from;
                periodEnd = to;
            }
        }
        return new ParsedStatement(bankName(), periodStart, periodEnd, rows);
    }

    private static void append(StringBuilder narration, String previousLine, String next) {
        if (narration.length() > 0 && previousLine != null && joinsWithSpace(previousLine, next)) {
            narration.append(' ');
        }
        narration.append(next);
    }

    /** See FULL_LINE_LENGTH: a short line wrapped at a space (unless the next piece starts a "/" field), a full one mid-token. */
    private static boolean joinsWithSpace(String previousLine, String next) {
        return previousLine.length() < FULL_LINE_LENGTH && !next.startsWith("/") && !previousLine.endsWith("/");
    }

    private static BigDecimal openingBalance(String extractedText) {
        boolean afterOpeningHeader = false;
        for (String rawLine : extractedText.split("\\R")) {
            String line = rawLine.trim();
            if (afterOpeningHeader) {
                Matcher summary = SUMMARY_LINE.matcher(line);
                if (summary.matches()) {
                    return StatementParsingSupport.parseAmount(summary.group(1));
                }
                afterOpeningHeader = false;
            }
            if (line.toUpperCase().startsWith("OPENING BALANCE")) {
                afterOpeningHeader = true;
            }
        }
        return null;
    }

    /**
     * The statement prints one amount per row with no Debit/Credit marker, so the running balance decides: the
     * previous balance plus the amount is a credit, minus it a debit. If neither adds up (a missing row, or no opening
     * balance to start from), the narration's own marker decides, then simply whether the balance went up.
     */
    private static ParsedTransactionRow.DebitCredit direction(
            BigDecimal amount, BigDecimal balance, BigDecimal previousBalance, String narration) {
        if (previousBalance != null) {
            if (previousBalance.add(amount).compareTo(balance) == 0) {
                return ParsedTransactionRow.DebitCredit.CREDIT;
            }
            if (previousBalance.subtract(amount).compareTo(balance) == 0) {
                return ParsedTransactionRow.DebitCredit.DEBIT;
            }
        }
        Matcher marker = DIRECTION_MARKER.matcher(narration);
        if (marker.find()) {
            String side = marker.group(1) != null ? marker.group(1) : marker.group(2);
            return side.equals("CR") ? ParsedTransactionRow.DebitCredit.CREDIT : ParsedTransactionRow.DebitCredit.DEBIT;
        }
        if (previousBalance != null && balance.compareTo(previousBalance) > 0) {
            return ParsedTransactionRow.DebitCredit.CREDIT;
        }
        return ParsedTransactionRow.DebitCredit.DEBIT;
    }
}
