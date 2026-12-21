package com.finance.statement;

import com.finance.domain.statement.TransferPairing;
import com.finance.domain.transaction.Transaction;
import com.finance.domain.transaction.TransactionSource;
import com.finance.domain.transaction.TransactionStatus;
import com.finance.domain.transaction.TransactionType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class TransferPairingTest {

    private final UUID userId = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();
    private final UUID ujjivan = UUID.randomUUID();

    private Transaction stored(UUID account, String date, String amount, TransactionType type, String reference) {
        return new Transaction(
                userId, account, null, null, LocalDate.parse(date), new BigDecimal(amount), "INR", "row", "row",
                type, TransactionSource.STATEMENT, reference, TransactionStatus.CONFIRMED);
    }

    private Optional<Transaction> find(Transaction credit, TransactionType rowType, UUID rowAccount, String date, String amount, Set<UUID> used) {
        return TransferPairing.counterpart("R1", new BigDecimal(amount), rowType, rowAccount, LocalDate.parse(date), List.of(credit), used);
    }

    @Test
    void aDebitInOneAccountPairsWithTheSameReferenceAndAmountCreditInAnother() {
        Transaction credit = stored(ujjivan, "2026-12-14", "10000.00", TransactionType.INCOME, "R1");

        assertThat(find(credit, TransactionType.EXPENSE, bob, "2026-12-14", "10000", new HashSet<>())).contains(credit);
    }

    @Test
    void doesNotPairOnTheSameSideTheSameAccountADifferentAmountOrNoReference() {
        Transaction credit = stored(ujjivan, "2026-12-14", "10000.00", TransactionType.INCOME, "R1");

        assertThat(find(credit, TransactionType.INCOME, bob, "2026-12-14", "10000", new HashSet<>())).isEmpty();
        assertThat(find(credit, TransactionType.EXPENSE, ujjivan, "2026-12-14", "10000", new HashSet<>())).isEmpty();
        assertThat(find(credit, TransactionType.EXPENSE, bob, "2026-12-14", "9999", new HashSet<>())).isEmpty();
        assertThat(TransferPairing.counterpart(null, new BigDecimal("10000"), TransactionType.EXPENSE, bob,
                LocalDate.parse("2026-12-14"), List.of(credit), new HashSet<>())).isEmpty();
    }

    @Test
    void anUnresolvedTypeIsNeverTreatedAsATransfer() {
        Transaction credit = stored(ujjivan, "2026-12-14", "10000.00", TransactionType.INCOME, "R1");

        assertThat(find(credit, TransactionType.UNKNOWN, bob, "2026-12-14", "10000", new HashSet<>())).isEmpty();
    }

    @Test
    void aTransactionAlreadyInATransferOrAlreadyTakenIsSkipped() {
        Transaction credit = stored(ujjivan, "2026-12-14", "10000.00", TransactionType.INCOME, "R1");
        Set<UUID> used = new HashSet<>(Set.of(credit.getId()));
        assertThat(find(credit, TransactionType.EXPENSE, bob, "2026-12-14", "10000", used)).isEmpty();

        credit.becomeTransferLeg(UUID.randomUUID());
        assertThat(find(credit, TransactionType.EXPENSE, bob, "2026-12-14", "10000", new HashSet<>())).isEmpty();
    }

    @Test
    void becomingATransferLegChangesIncomeAndExpenseToTheirTransferSideAndKeepsTransferTypes() {
        Transaction income = stored(ujjivan, "2026-12-14", "1.00", TransactionType.INCOME, "R1");
        Transaction expense = stored(bob, "2026-12-14", "1.00", TransactionType.EXPENSE, "R1");
        Transaction card = stored(bob, "2026-12-14", "1.00", TransactionType.CARD_PAYMENT_OUT, "R2");
        UUID group = UUID.randomUUID();

        income.becomeTransferLeg(group);
        expense.becomeTransferLeg(group);
        card.becomeTransferLeg(group);

        assertThat(income.getTransactionType()).isEqualTo(TransactionType.TRANSFER_IN);
        assertThat(expense.getTransactionType()).isEqualTo(TransactionType.TRANSFER_OUT);
        assertThat(card.getTransactionType()).isEqualTo(TransactionType.CARD_PAYMENT_OUT);
        assertThat(income.getTransferGroupId()).isEqualTo(group);
    }

    @Test
    void ofSeveralCandidatesTheClosestInDateIsChosen() {
        Transaction far = stored(ujjivan, "2026-12-20", "10000.00", TransactionType.INCOME, "R1");
        Transaction near = stored(ujjivan, "2026-12-15", "10000.00", TransactionType.INCOME, "R1");

        assertThat(TransferPairing.counterpart("R1", new BigDecimal("10000"), TransactionType.EXPENSE, bob,
                LocalDate.parse("2026-12-14"), List.of(far, near), new HashSet<>())).contains(near);
    }
}
