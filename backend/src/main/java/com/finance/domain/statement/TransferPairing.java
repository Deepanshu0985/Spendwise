package com.finance.domain.statement;

import com.finance.domain.transaction.Transaction;
import com.finance.domain.transaction.TransactionType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Money moved between two of the person's own accounts shows up in both statements: out of one (BOB) and into the other
 * (Ujjivan), with the same UPI reference and amount. Neither is income or spending. Two rows are the two legs of one
 * transfer when they share a payment reference and an amount, sit in different accounts, and are on opposite sides.
 * (The same reference on the same side is a repeated row, a duplicate - see DuplicateScorer.)
 *
 * Framework-free, like DuplicateScorer.
 */
public final class TransferPairing {

    private TransferPairing() {
    }

    /** Whether a transaction already stored is the opposite leg of a row staged in {@code accountId} with type {@code rowType}. */
    public static boolean isOtherLegOfATransfer(TransactionType rowType, UUID accountId, Transaction candidate) {
        return !accountId.equals(candidate.getAccountId()) && oppositeSides(rowType, candidate.getTransactionType());
    }

    /** True only when both sides are known and differ; an unresolved type is never assumed to be a transfer. */
    public static boolean oppositeSides(TransactionType a, TransactionType b) {
        return a != null && b != null && !a.isUnknown() && !b.isUnknown() && a.isDebitSide() != b.isDebitSide();
    }

    /**
     * The not-yet-paired stored transaction that is the other leg of a row with this reference, amount and side: the closest
     * in date if several qualify. Transactions in {@code used} were already taken by an earlier row.
     */
    public static Optional<Transaction> counterpart(
            String reference, BigDecimal amount, TransactionType rowType, UUID accountId, LocalDate date,
            List<Transaction> candidates, Set<UUID> used) {
        if (reference == null || reference.isBlank()) {
            return Optional.empty();
        }
        Transaction best = null;
        long bestGap = Long.MAX_VALUE;
        for (Transaction candidate : candidates) {
            if (used.contains(candidate.getId()) || candidate.getTransferGroupId() != null
                    || !reference.equals(candidate.getExternalTransactionId())
                    || candidate.getAmount().compareTo(amount) != 0
                    || !isOtherLegOfATransfer(rowType, accountId, candidate)) {
                continue;
            }
            long gap = Math.abs(ChronoUnit.DAYS.between(date, candidate.getTransactionDate()));
            if (gap < bestGap) {
                best = candidate;
                bestGap = gap;
            }
        }
        return Optional.ofNullable(best);
    }
}
