package com.finance.domain.assistant;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Port - implemented by infrastructure.persistence.assistant.AssistantProposalRepositoryImpl. */
public interface AssistantProposalRepository {

    void save(AssistantProposal proposal);

    Optional<AssistantProposal> findByIdAndUserId(UUID id, UUID userId);

    /**
     * Atomically takes a still-pending, unexpired proposal and marks it applied, in one statement, so two Apply clicks (or two
     * tabs) can never both carry it out. Empty when it is not pending any more, has expired, or is not the user's.
     */
    Optional<AssistantProposal> claimPending(UUID id, UUID userId, Instant now);

    /** Cancels a pending proposal; false if it was not pending. */
    boolean cancelPending(UUID id, UUID userId, Instant now);

    /** A new proposal replaces any earlier one still waiting: only one change is ever on offer at a time. */
    int cancelAllPending(UUID userId, Instant now);
}
