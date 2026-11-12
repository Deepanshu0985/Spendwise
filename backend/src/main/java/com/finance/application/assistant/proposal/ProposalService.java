package com.finance.application.assistant.proposal;

import com.finance.application.bulk.BulkCategorizationService.StagedUndo;
import com.finance.application.bulk.BulkCategorizationService.TransactionSnapshot;
import com.finance.domain.assistant.AssistantProposal;

import java.util.List;
import java.util.UUID;

/**
 * Where a change the assistant prepared becomes a change a person made. The assistant can create a proposal (through its
 * one proposing tool); only the person's own Apply or Cancel request, which needs their session, can resolve it.
 */
public interface ProposalService {

    /** Short-lived: a suggestion that sat there for an hour is not what the person last saw. */
    int LIFETIME_MINUTES = 15;

    /** Freezes the list of rows and replaces any earlier unresolved proposal. The rows are not re-checked here; Apply re-checks them. */
    AssistantProposal create(
            UUID userId, AssistantProposal.Kind kind, UUID statementId, List<UUID> targetIds, UUID categoryId, UUID merchantId, boolean rememberPayee);

    /**
     * Carries out exactly the frozen change, once, as the signed-in person, through the same operation as a manual bulk edit.
     * Nothing at all changes if any row is no longer the person's or no longer eligible.
     *
     * @throws com.finance.application.exception.NotFoundException no such proposal for this person
     * @throws com.finance.application.exception.ConflictException already applied, cancelled or expired
     */
    ApplyOutcome apply(UUID userId, UUID proposalId);

    void cancel(UUID userId, UUID proposalId);

    /** What happened, plus the snapshot that undoes it (staged rows or saved transactions, whichever the proposal was). */
    record ApplyOutcome(
            AssistantProposal.Kind kind, UUID statementId, int changedCount, int skippedWithSplits, StagedUndo stagedUndo,
            List<TransactionSnapshot> ledgerUndo) {
    }
}
