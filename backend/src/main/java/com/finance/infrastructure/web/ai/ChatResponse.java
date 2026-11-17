package com.finance.infrastructure.web.ai;

import com.finance.application.assistant.AssistantReply;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record ChatResponse(
        String answer, List<ToolUse> toolsUsed, List<Source> sources, boolean fallback, int remainingMessagesToday, Proposal proposal) {

    public record ToolUse(String name, String context) {
    }

    /** A transaction the answer looked at. The record id is deliberately not exposed: the model never saw it either. */
    public record Source(LocalDate date, String description, String merchant, BigDecimal amount, String currency, String type) {
    }

    /** A change prepared for the person to approve; nothing has been changed. Apply and cancel go to /ai/proposals/{id}. */
    public record Proposal(
            java.util.UUID id, String scope, java.util.UUID statementId, String categoryName, String merchantName, boolean rememberPayee, int rowCount,
            List<Row> rows, int moreRows, int skippedWithSplits, java.time.Instant expiresAt) {
    }

    public record Row(LocalDate date, String description, BigDecimal amount, String currency, String currentCategory) {
    }

    public static ChatResponse from(AssistantReply reply) {
        return new ChatResponse(
                reply.answer(), reply.toolsUsed().stream().map(t -> new ToolUse(t.name(), t.context())).toList(),
                reply.sources().stream().map(s -> new Source(s.date(), s.description(), s.merchant(), s.amount(), s.currency(), s.type())).toList(),
                reply.fallback(), reply.remainingMessagesToday(),
                reply.proposal() == null ? null : proposal(reply.proposal()));
    }

    private static Proposal proposal(com.finance.application.assistant.ProposalView v) {
        return new Proposal(
                v.id(), v.scope(), v.statementId(), v.categoryName(), v.merchantName(), v.rememberPayee(), v.rowCount(),
                v.rows().stream().map(r -> new Row(r.date(), r.description(), r.amount(), r.currency(), r.currentCategory())).toList(),
                v.moreRows(), v.skippedWithSplits(), v.expiresAt());
    }
}
