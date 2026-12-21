package com.finance.application.transaction;

import com.finance.domain.statement.Statement;
import com.finance.domain.statement.StatementRepository;
import com.finance.domain.statement.StatementStatus;
import com.finance.domain.statement.StatementTransaction;
import com.finance.domain.statement.StatementTransactionRepository;
import com.finance.domain.statement.TransferPairing;
import com.finance.domain.transaction.Transaction;
import com.finance.domain.transaction.TransactionRepository;
import com.finance.domain.transaction.TransactionSource;
import com.finance.domain.transaction.TransactionStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class TransferPairingServiceImpl implements TransferPairingService {

    private final TransactionRepository transactionRepository;
    private final StatementTransactionRepository statementTransactionRepository;
    private final StatementRepository statementRepository;

    public TransferPairingServiceImpl(
            TransactionRepository transactionRepository,
            StatementTransactionRepository statementTransactionRepository,
            StatementRepository statementRepository) {
        this.transactionRepository = transactionRepository;
        this.statementTransactionRepository = statementTransactionRepository;
        this.statementRepository = statementRepository;
    }

    @Override
    @Transactional
    public Result pairExisting(UUID userId) {
        int paired = pairStoredTransactions(userId);
        int recovered = recoverSkippedLegs(userId);
        return new Result(paired, recovered);
    }

    /** Two stored transactions with the same payment reference and amount, in different accounts, on opposite sides. */
    private int pairStoredTransactions(UUID userId) {
        Map<String, List<Transaction>> byReference = new LinkedHashMap<>();
        for (Transaction transaction : transactionRepository.findUnpairedWithReference(userId)) {
            byReference.computeIfAbsent(transaction.getExternalTransactionId(), key -> new ArrayList<>()).add(transaction);
        }
        int pairs = 0;
        Set<UUID> used = new HashSet<>();
        for (List<Transaction> group : byReference.values()) {
            for (Transaction first : group) {
                if (used.contains(first.getId())) {
                    continue;
                }
                Optional<Transaction> other = TransferPairing.counterpart(
                        first.getExternalTransactionId(), first.getAmount(), first.getTransactionType(), first.getAccountId(),
                        first.getTransactionDate(), group, used);
                if (other.isPresent()) {
                    UUID transferGroup = UUID.randomUUID();
                    first.becomeTransferLeg(transferGroup);
                    other.get().becomeTransferLeg(transferGroup);
                    transactionRepository.save(first);
                    transactionRepository.save(other.get());
                    used.add(first.getId());
                    used.add(other.get().getId());
                    pairs++;
                }
            }
        }
        return pairs;
    }

    /**
     * A row an imported statement skipped as an exact duplicate of a transaction that is really the other half of a transfer.
     * The transaction it pointed at is kept and the skipped row is imported now as the opposite leg of a transfer.
     */
    private int recoverSkippedLegs(UUID userId) {
        int recovered = 0;
        Map<UUID, Statement> statements = new LinkedHashMap<>();
        for (StatementTransaction row : statementTransactionRepository.findSkippedExactDuplicates(userId)) {
            Statement statement = statements.computeIfAbsent(row.getStatementId(),
                    id -> statementRepository.findByIdAndUserId(id, userId).orElse(null));
            if (statement == null || statement.getStatus() != StatementStatus.IMPORTED) {
                continue;
            }
            Transaction kept = transactionRepository.findByIdAndUserId(row.getDuplicateOfTransactionId(), userId).orElse(null);
            UUID accountId = row.effectiveAccountId(statement.getAccountId());
            if (kept == null || kept.getTransferGroupId() != null || kept.getStatus() != TransactionStatus.CONFIRMED
                    || kept.getAmount().compareTo(row.getAmount()) != 0
                    || !TransferPairing.isOtherLegOfATransfer(row.getSuggestedTransactionType(), accountId, kept)) {
                continue;
            }
            Transaction leg = new Transaction(
                    userId, accountId, row.getSuggestedMerchantId(), row.getSuggestedCategoryId(), row.getTransactionDate(),
                    row.getAmount(), row.getCurrency(), row.getNormalizedDescription(), row.getRawDescription(),
                    row.getSuggestedTransactionType(), TransactionSource.STATEMENT, row.getExternalReference(), TransactionStatus.CONFIRMED);
            UUID group = UUID.randomUUID();
            leg.becomeTransferLeg(group);
            kept.becomeTransferLeg(group);
            transactionRepository.save(kept);
            leg = transactionRepository.save(leg);
            row.markPromoted(leg.getId());
            statementTransactionRepository.save(row);
            recovered++;
        }
        return recovered;
    }
}
