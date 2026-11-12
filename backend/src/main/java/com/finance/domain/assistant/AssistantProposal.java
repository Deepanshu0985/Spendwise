package com.finance.domain.assistant;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A change the assistant prepared and a person has not yet approved: set a category and/or merchant on a frozen list of rows
 * (saved transactions, or the rows of one statement awaiting review). The list never changes after creation.
 */
public record AssistantProposal(
        UUID id,
        UUID userId,
        Kind kind,
        UUID statementId,
        List<UUID> targetIds,
        UUID categoryId,
        UUID merchantId,
        boolean rememberPayee,
        Status status,
        Instant createdAt,
        Instant expiresAt) {

    public enum Kind {
        LEDGER, STATEMENT
    }

    public enum Status {
        PENDING, APPLIED, CANCELLED
    }

    public boolean expiredAt(Instant now) {
        return !now.isBefore(expiresAt);
    }
}
