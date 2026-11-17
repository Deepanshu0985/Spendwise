package com.finance.application.assistant;

import java.util.UUID;

/**
 * A tool that also needs to know what the person has open on screen. Kept as its own interface rather than a default method on
 * AssistantTool on purpose: each tool's own execute is @Transactional (that is what sets the tenant for row-level security), and a
 * default method that merely called it would run outside that transaction, where every query returns nothing.
 */
public interface ContextualAssistantTool extends AssistantTool {

    /** Must be @Transactional itself, like every tool's execute. */
    ToolResult execute(UUID userId, ToolContext context, String argumentsJson);
}
