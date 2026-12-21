package com.finance.statement;

import com.finance.application.transaction.TransferPairingService;
import com.finance.application.transaction.TransferPairingServiceImpl;
import com.finance.domain.statement.DuplicateMatch;
import com.finance.domain.statement.DuplicateReason;
import com.finance.domain.statement.DuplicateStatus;
import com.finance.domain.statement.Statement;
import com.finance.domain.statement.StatementRepository;
import com.finance.domain.statement.StatementStatus;
import com.finance.domain.statement.StatementTransaction;
import com.finance.domain.statement.StatementTransactionRepository;
import com.finance.domain.transaction.Transaction;
import com.finance.domain.transaction.TransactionRepository;
import com.finance.domain.transaction.TransactionSource;
import com.finance.domain.transaction.TransactionStatus;
import com.finance.domain.transaction.TransactionType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The one-off repair for what was imported before transfers between own accounts were recognised. */
class TransferPairingServiceTest {

    private final UUID userId = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();
    private final UUID ujjivan = UUID.randomUUID();

    private TransactionRepository transactions;
    private StatementTransactionRepository stagedRows;
    private StatementRepository statements;
    private TransferPairingService service;

    @BeforeEach
    void setUp() {
        transactions = mock(TransactionRepository.class);
        stagedRows = mock(StatementTransactionRepository.class);
        statements = mock(StatementRepository.class);
        when(transactions.save(any(Transaction.class))).thenAnswer(call -> call.getArgument(0));
        when(transactions.findUnpairedWithReference(userId)).thenReturn(List.of());
        when(stagedRows.findSkippedExactDuplicates(userId)).thenReturn(List.of());
        service = new TransferPairingServiceImpl(transactions, stagedRows, statements);
    }

    private Transaction stored(UUID account, String amount, TransactionType type, String reference) {
        return new Transaction(
                userId, account, null, null, LocalDate.parse("2026-12-14"), new BigDecimal(amount), "INR", "row", "row", type,
                TransactionSource.STATEMENT, reference, TransactionStatus.CONFIRMED);
    }

    @Test
    void twoStoredTransactionsOfOnePaymentInDifferentAccountsBecomeOneTransfer() {
        Transaction out = stored(bob, "10000.00", TransactionType.EXPENSE, "R1");
        Transaction in = stored(ujjivan, "10000.00", TransactionType.INCOME, "R1");
        Transaction unrelated = stored(bob, "500.00", TransactionType.EXPENSE, "R2");
        when(transactions.findUnpairedWithReference(userId)).thenReturn(List.of(out, in, unrelated));

        TransferPairingService.Result result = service.pairExisting(userId);

        assertThat(result.paired()).isEqualTo(1);
        assertThat(out.getTransactionType()).isEqualTo(TransactionType.TRANSFER_OUT);
        assertThat(in.getTransactionType()).isEqualTo(TransactionType.TRANSFER_IN);
        assertThat(out.getTransferGroupId()).isNotNull().isEqualTo(in.getTransferGroupId());
        assertThat(unrelated.getTransactionType()).isEqualTo(TransactionType.EXPENSE);
        verify(transactions, times(2)).save(any(Transaction.class));
    }

    @Test
    void aLegSkippedAsADuplicateWhenItsStatementWasImportedIsAddedBackAsTheOtherHalf() {
        // Ujjivan's credit was already imported; BOB's debit of the same payment was skipped as an "exact duplicate".
        Transaction credit = stored(ujjivan, "10000.00", TransactionType.INCOME, "R1");
        UUID statementId = UUID.randomUUID();
        StatementTransaction skipped = new StatementTransaction(
                userId, statementId, LocalDate.parse("2026-12-14"), new BigDecimal("10000.00"), "INR", "UPI/R1/x", "UPI/R1/x",
                null, null, TransactionType.EXPENSE, new BigDecimal("0.60"), "p1r1", "R1");
        skipped.applyDuplicateScore(new DuplicateMatch(DuplicateStatus.DUPLICATE, DuplicateReason.EXACT_REFERENCE, credit.getId()));
        Statement bobStatement = mock(Statement.class);
        when(bobStatement.getStatus()).thenReturn(StatementStatus.IMPORTED);
        when(bobStatement.getAccountId()).thenReturn(bob);
        when(stagedRows.findSkippedExactDuplicates(userId)).thenReturn(List.of(skipped));
        when(statements.findByIdAndUserId(statementId, userId)).thenReturn(Optional.of(bobStatement));
        when(transactions.findByIdAndUserId(credit.getId(), userId)).thenReturn(Optional.of(credit));

        TransferPairingService.Result result = service.pairExisting(userId);

        assertThat(result.recovered()).isEqualTo(1);
        ArgumentCaptor<Transaction> saved = ArgumentCaptor.forClass(Transaction.class);
        verify(transactions, times(2)).save(saved.capture());
        Transaction newLeg = saved.getAllValues().stream().filter(t -> t.getAccountId().equals(bob)).findFirst().orElseThrow();
        assertThat(newLeg.getTransactionType()).isEqualTo(TransactionType.TRANSFER_OUT);
        assertThat(credit.getTransactionType()).isEqualTo(TransactionType.TRANSFER_IN);
        assertThat(newLeg.getTransferGroupId()).isNotNull().isEqualTo(credit.getTransferGroupId());
        assertThat(skipped.getCanonicalTransactionId()).isEqualTo(newLeg.getId());
        verify(stagedRows).save(skipped);
    }

    @Test
    void aSkippedRowOfTheSameSideInTheSameAccountIsARealDuplicateAndIsLeftAlone() {
        Transaction first = stored(bob, "10000.00", TransactionType.EXPENSE, "R1");
        UUID statementId = UUID.randomUUID();
        StatementTransaction repeated = new StatementTransaction(
                userId, statementId, LocalDate.parse("2026-12-14"), new BigDecimal("10000.00"), "INR", "x", "x",
                null, null, TransactionType.EXPENSE, new BigDecimal("0.60"), "p1r1", "R1");
        repeated.applyDuplicateScore(new DuplicateMatch(DuplicateStatus.DUPLICATE, DuplicateReason.EXACT_REFERENCE, first.getId()));
        Statement statement = mock(Statement.class);
        when(statement.getStatus()).thenReturn(StatementStatus.IMPORTED);
        when(statement.getAccountId()).thenReturn(bob);
        when(stagedRows.findSkippedExactDuplicates(userId)).thenReturn(List.of(repeated));
        when(statements.findByIdAndUserId(statementId, userId)).thenReturn(Optional.of(statement));
        when(transactions.findByIdAndUserId(first.getId(), userId)).thenReturn(Optional.of(first));

        TransferPairingService.Result result = service.pairExisting(userId);

        assertThat(result.recovered()).isZero();
        assertThat(first.getTransactionType()).isEqualTo(TransactionType.EXPENSE);
    }
}
