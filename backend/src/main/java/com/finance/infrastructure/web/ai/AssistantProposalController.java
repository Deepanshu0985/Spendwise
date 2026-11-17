package com.finance.infrastructure.web.ai;

import com.finance.application.assistant.proposal.ProposalService;
import com.finance.application.assistant.proposal.ProposalService.ApplyOutcome;
import com.finance.infrastructure.tenancy.TenantContext;
import com.finance.infrastructure.web.bulk.BulkRequests;
import com.finance.infrastructure.web.common.ApiResponse;
import com.finance.infrastructure.web.common.CurrentUserGuard;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * The person's side of a change the assistant prepared. These are ordinary requests made with their session and CSRF token;
 * the assistant has no tool that reaches them, so a change can only ever be approved by the person, on the card they were shown.
 */
@RestController
@RequestMapping("/api/v1/ai/proposals")
public class AssistantProposalController {

    public record ApplyResponse(
            String kind, UUID statementId, int changedCount, int skippedWithSplits, BulkRequests.StagedUndoRequest stagedUndo,
            BulkRequests.LedgerUndoRequest ledgerUndo) {
    }

    private final ProposalService proposals;
    private final TenantContext tenantContext;

    public AssistantProposalController(ProposalService proposals, TenantContext tenantContext) {
        this.proposals = proposals;
        this.tenantContext = tenantContext;
    }

    @PostMapping("/{id}/apply")
    public ApiResponse<ApplyResponse> apply(@PathVariable UUID id) {
        ApplyOutcome outcome = proposals.apply(CurrentUserGuard.require(tenantContext), id);
        return ApiResponse.of(new ApplyResponse(
                outcome.kind().name(), outcome.statementId(), outcome.changedCount(), outcome.skippedWithSplits(),
                outcome.stagedUndo() == null ? null : BulkRequests.fromStaged(outcome.stagedUndo()),
                outcome.ledgerUndo() == null ? null : BulkRequests.fromLedger(outcome.ledgerUndo())));
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<Void> cancel(@PathVariable UUID id) {
        proposals.cancel(CurrentUserGuard.require(tenantContext), id);
        return ResponseEntity.noContent().build();
    }
}
