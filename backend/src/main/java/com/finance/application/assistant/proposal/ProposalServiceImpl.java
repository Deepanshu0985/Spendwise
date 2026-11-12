package com.finance.application.assistant.proposal;

import com.finance.application.bulk.BulkCategorizationService;
import com.finance.application.bulk.BulkCategorizationService.LedgerResult;
import com.finance.application.bulk.BulkCategorizationService.StagedResult;
import com.finance.application.exception.ConflictException;
import com.finance.application.exception.NotFoundException;
import com.finance.domain.assistant.AssistantProposal;
import com.finance.domain.assistant.AssistantProposalRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class ProposalServiceImpl implements ProposalService {

    private final AssistantProposalRepository repository;
    private final BulkCategorizationService bulk;
    private final Clock clock;

    public ProposalServiceImpl(AssistantProposalRepository repository, BulkCategorizationService bulk, Clock clock) {
        this.repository = repository;
        this.bulk = bulk;
        this.clock = clock;
    }

    @Override
    @Transactional
    public AssistantProposal create(
            UUID userId, AssistantProposal.Kind kind, UUID statementId, List<UUID> targetIds, UUID categoryId, UUID merchantId, boolean rememberPayee) {
        Instant now = clock.instant();
        repository.cancelAllPending(userId, now);
        AssistantProposal proposal = new AssistantProposal(
                UUID.randomUUID(), userId, kind, statementId, List.copyOf(targetIds), categoryId, merchantId, rememberPayee,
                AssistantProposal.Status.PENDING, now, now.plus(Duration.ofMinutes(LIFETIME_MINUTES)));
        repository.save(proposal);
        return proposal;
    }

    @Override
    @Transactional
    public ApplyOutcome apply(UUID userId, UUID proposalId) {
        Instant now = clock.instant();
        AssistantProposal seen = repository.findByIdAndUserId(proposalId, userId).orElseThrow(() -> new NotFoundException("That change was not found."));
        // Taking it and carrying it out are one transaction: if any row is no longer eligible the bulk operation refuses the
        // whole batch, this rolls back, and the proposal is still pending (not used up by a failure).
        AssistantProposal proposal = repository.claimPending(proposalId, userId, now).orElseThrow(() -> unavailable(seen, now));

        if (proposal.kind() == AssistantProposal.Kind.STATEMENT) {
            StagedResult result = bulk.changeStagedRows(
                    userId, proposal.statementId(),
                    new BulkCategorizationService.StagedChange(proposal.targetIds(), proposal.categoryId(), proposal.merchantId(), proposal.rememberPayee()));
            return new ApplyOutcome(proposal.kind(), proposal.statementId(), result.changedCount(), 0, result.undo(), null);
        }
        LedgerResult result = bulk.changeTransactions(
                userId, new BulkCategorizationService.LedgerChange(proposal.targetIds(), proposal.categoryId(), proposal.merchantId()));
        return new ApplyOutcome(proposal.kind(), null, result.changed().size(), result.skippedWithSplits(), null, result.undo());
    }

    @Override
    @Transactional
    public void cancel(UUID userId, UUID proposalId) {
        AssistantProposal seen = repository.findByIdAndUserId(proposalId, userId).orElseThrow(() -> new NotFoundException("That change was not found."));
        if (seen.status() == AssistantProposal.Status.APPLIED) {
            throw new ConflictException("That change has already been applied.");
        }
        repository.cancelPending(proposalId, userId, clock.instant()); // already cancelled or expired: nothing to do, and no harm
    }

    private ConflictException unavailable(AssistantProposal proposal, Instant now) {
        if (proposal.status() == AssistantProposal.Status.APPLIED) {
            return new ConflictException("That change has already been applied.");
        }
        if (proposal.status() == AssistantProposal.Status.CANCELLED) {
            return new ConflictException("That change was cancelled. Ask the assistant again if you still want it.");
        }
        return new ConflictException(
                proposal.expiredAt(now)
                        ? "That change expired. Ask the assistant again so it is checked against your data as it is now."
                        : "That change can no longer be applied. Ask the assistant again.");
    }
}
