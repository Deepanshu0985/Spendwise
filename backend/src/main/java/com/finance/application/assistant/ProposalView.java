package com.finance.application.assistant;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * A prepared change as the person sees it, to review before approving: what will be set, on exactly which rows. The id is
 * how the person's own Apply click refers to it; the model never receives it and has no tool that could use it.
 */
public record ProposalView(
        UUID id,
        String scope,
        UUID statementId,
        String categoryName,
        String merchantName,
        boolean rememberPayee,
        int rowCount,
        List<Row> rows,
        int moreRows,
        int skippedWithSplits,
        Instant expiresAt) {

    /** One row that would change. currentCategory is what it has now, null when it has none. */
    public record Row(LocalDate date, String description, BigDecimal amount, String currency, String currentCategory) {
    }
}
