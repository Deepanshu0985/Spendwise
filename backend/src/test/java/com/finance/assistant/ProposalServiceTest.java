package com.finance.assistant;

import com.finance.application.assistant.proposal.ProposalService;
import com.finance.application.assistant.proposal.ProposalServiceImpl;
import com.finance.application.bulk.BulkCategorizationService;
import com.finance.application.exception.ConflictException;
import com.finance.application.exception.NotFoundException;
import com.finance.domain.assistant.AssistantProposal;
import com.finance.domain.assistant.AssistantProposalRepository;
import com.finance.domain.statement.StatementTransaction;
import com.finance.domain.transaction.Transaction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The rules of a proposal that need a clock: it expires, it is used once, and a newer one replaces an older one. */
class ProposalServiceTest {

    private static final class MovableClock extends Clock {
        private Instant now = Instant.parse("2026-11-12T10:00:00Z");

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    /** An in-memory stand-in for the table, applying the same conditions the real conditional UPDATE does. */
    private static final class InMemoryRepository implements AssistantProposalRepository {
        final List<AssistantProposal> stored = new ArrayList<>();

        private void replace(AssistantProposal old, AssistantProposal.Status status) {
            stored.remove(old);
            stored.add(new AssistantProposal(old.id(), old.userId(), old.kind(), old.statementId(), old.targetIds(), old.categoryId(), old.merchantId(),
                    old.rememberPayee(), status, old.createdAt(), old.expiresAt()));
        }

        @Override
        public void save(AssistantProposal proposal) {
            stored.add(proposal);
        }

        @Override
        public Optional<AssistantProposal> findByIdAndUserId(UUID id, UUID userId) {
            return stored.stream().filter(p -> p.id().equals(id) && p.userId().equals(userId)).findFirst();
        }

        @Override
        public Optional<AssistantProposal> claimPending(UUID id, UUID userId, Instant now) {
            Optional<AssistantProposal> found = findByIdAndUserId(id, userId)
                    .filter(p -> p.status() == AssistantProposal.Status.PENDING && p.expiresAt().isAfter(now));
            found.ifPresent(p -> replace(p, AssistantProposal.Status.APPLIED));
            return found;
        }

        @Override
        public boolean cancelPending(UUID id, UUID userId, Instant now) {
            Optional<AssistantProposal> found = findByIdAndUserId(id, userId).filter(p -> p.status() == AssistantProposal.Status.PENDING);
            found.ifPresent(p -> replace(p, AssistantProposal.Status.CANCELLED));
            return found.isPresent();
        }

        @Override
        public int cancelAllPending(UUID userId, Instant now) {
            int n = 0;
            for (AssistantProposal p : List.copyOf(stored)) {
                if (p.userId().equals(userId) && p.status() == AssistantProposal.Status.PENDING) {
                    replace(p, AssistantProposal.Status.CANCELLED);
                    n++;
                }
            }
            return n;
        }
    }

    /** Records what it was asked to change; the real operation is covered by BulkCategorizationIT. */
    private static final class RecordingBulk implements BulkCategorizationService {
        final List<UUID> changedLedgerIds = new ArrayList<>();

        @Override
        public StagedResult changeStagedRows(UUID userId, UUID statementId, StagedChange change) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<StatementTransaction> undoStagedRows(UUID userId, UUID statementId, StagedUndo undo) {
            throw new UnsupportedOperationException();
        }

        @Override
        public LedgerResult changeTransactions(UUID userId, LedgerChange change) {
            changedLedgerIds.addAll(change.transactionIds());
            return new LedgerResult(List.<Transaction>of(), 0, List.of());
        }

        @Override
        public List<Transaction> undoTransactions(UUID userId, List<TransactionSnapshot> snapshots) {
            throw new UnsupportedOperationException();
        }
    }

    private MovableClock clock;
    private InMemoryRepository repository;
    private RecordingBulk bulk;
    private ProposalService service;
    private final UUID user = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        clock = new MovableClock();
        repository = new InMemoryRepository();
        bulk = new RecordingBulk();
        service = new ProposalServiceImpl(repository, bulk, clock);
    }

    private AssistantProposal proposal(UUID... rows) {
        return service.create(user, AssistantProposal.Kind.LEDGER, null, List.of(rows), UUID.randomUUID(), null, false);
    }

    @Test
    void appliesTheFrozenRowsOnceWithinItsLifetime() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        AssistantProposal p = proposal(a, b);
        clock.advance(Duration.ofMinutes(ProposalService.LIFETIME_MINUTES - 1));

        service.apply(user, p.id());
        assertThat(bulk.changedLedgerIds).containsExactly(a, b);
        assertThatThrownBy(() -> service.apply(user, p.id())).isInstanceOf(ConflictException.class).hasMessageContaining("already been applied");
        assertThat(bulk.changedLedgerIds).as("the second attempt changed nothing").hasSize(2);
    }

    @Test
    void anExpiredProposalCannotBeAppliedAndSaysSo() {
        AssistantProposal p = proposal(UUID.randomUUID());
        clock.advance(Duration.ofMinutes(ProposalService.LIFETIME_MINUTES));

        assertThatThrownBy(() -> service.apply(user, p.id())).isInstanceOf(ConflictException.class).hasMessageContaining("expired");
        assertThat(bulk.changedLedgerIds).isEmpty();
    }

    @Test
    void aNewProposalCancelsTheOlderOneStillWaiting() {
        AssistantProposal first = proposal(UUID.randomUUID());
        AssistantProposal second = proposal(UUID.randomUUID());

        assertThatThrownBy(() -> service.apply(user, first.id())).isInstanceOf(ConflictException.class).hasMessageContaining("cancelled");
        service.apply(user, second.id());
        assertThat(bulk.changedLedgerIds).hasSize(1);
    }

    @Test
    void anotherPersonsProposalIsNotFoundAndOneProposalOfAnotherDoesNotCancelMine() {
        AssistantProposal mine = proposal(UUID.randomUUID());
        UUID stranger = UUID.randomUUID();

        assertThatThrownBy(() -> service.apply(stranger, mine.id())).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.cancel(stranger, mine.id())).isInstanceOf(NotFoundException.class);
        service.create(stranger, AssistantProposal.Kind.LEDGER, null, List.of(UUID.randomUUID()), UUID.randomUUID(), null, false);
        service.apply(user, mine.id()); // the stranger's new proposal did not replace mine
        assertThat(bulk.changedLedgerIds).hasSize(1);
    }

    @Test
    void cancellingTwiceIsHarmlessButCancellingAnAppliedChangeIsRefused() {
        AssistantProposal p = proposal(UUID.randomUUID());
        service.cancel(user, p.id());
        service.cancel(user, p.id());

        AssistantProposal applied = proposal(UUID.randomUUID());
        service.apply(user, applied.id());
        assertThatThrownBy(() -> service.cancel(user, applied.id())).isInstanceOf(ConflictException.class);
    }
}
