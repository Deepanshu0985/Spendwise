package com.finance.application.assistant;

import java.util.UUID;

/**
 * What the screen can tell the assistant about where the person is, sent with the question and never trusted: a tool that uses
 * it checks it belongs to the person like any other id. Today only the statement open for review.
 */
public record ToolContext(UUID openStatementId) {

    public static final ToolContext EMPTY = new ToolContext(null);
}
