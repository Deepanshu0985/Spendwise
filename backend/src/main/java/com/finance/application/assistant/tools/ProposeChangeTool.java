package com.finance.application.assistant.tools;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.finance.application.ai.ToolSpec;
import com.finance.application.ai.UntrustedText;
import com.finance.application.assistant.ContextualAssistantTool;
import com.finance.application.assistant.ProposalView;
import com.finance.application.assistant.ToolArgumentException;
import com.finance.application.assistant.ToolArguments;
import com.finance.application.assistant.ToolContext;
import com.finance.application.assistant.ToolResult;
import com.finance.application.assistant.proposal.ProposalService;
import com.finance.domain.assistant.AssistantProposal;
import com.finance.domain.category.Category;
import com.finance.domain.statement.ReviewStatus;
import com.finance.domain.statement.Statement;
import com.finance.domain.statement.StatementRepository;
import com.finance.domain.statement.StatementStatus;
import com.finance.domain.statement.StatementTransaction;
import com.finance.domain.statement.StatementTransactionRepository;
import com.finance.domain.transaction.Transaction;
import com.finance.domain.transaction.TransactionLookup;
import com.finance.domain.transaction.TransactionSplitRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The only way the assistant can touch anyone's data, and it does not touch it: it PREPARES a change. The model names a
 * category (and/or merchant) and filters that select rows; this tool resolves them to concrete rows from the person's own
 * records, freezes that list as a proposal, and hands the proposal to the screen as a card. Nothing changes until the person
 * presses Apply, which is an ordinary request made with their session and that no tool can make (D-24).
 *
 * Deliberately narrow: only a category and/or an existing merchant can be set; at least one narrowing filter is required (no
 * "change everything"); at most 200 rows; exact matches only (a guess at spelling is fine for a question, not for a change);
 * transactions divided across categories are left out; names that look like instructions are neutralised before the model
 * sees them. Every one of these is a limit on what a hostile description could talk the model into proposing, and the card
 * lists the exact rows, so it is still the person's decision.
 */
@Component
public class ProposeChangeTool implements ContextualAssistantTool {

    public static final String NAME = "propose_category_change";
    static final int MAX_ROWS = 200;
    private static final int PREVIEW_ROWS = 25;
    private static final int SAMPLE_FOR_MODEL = 5;
    private static final int MAX_WORDS = 6;

    private final TransactionSearch search;
    private final ProposalService proposals;
    private final StatementRepository statementRepository;
    private final StatementTransactionRepository stagedRepository;
    private final TransactionSplitRepository splitRepository;
    private final ObjectMapper mapper;

    public ProposeChangeTool(
            TransactionSearch search,
            ProposalService proposals,
            StatementRepository statementRepository,
            StatementTransactionRepository stagedRepository,
            TransactionSplitRepository splitRepository,
            ObjectMapper mapper) {
        this.search = search;
        this.proposals = proposals;
        this.statementRepository = statementRepository;
        this.stagedRepository = stagedRepository;
        this.splitRepository = splitRepository;
        this.mapper = mapper;
    }

    @Override
    public ToolSpec spec() {
        return new ToolSpec(NAME,
                "Prepares a change for the user to review and approve: set a category (and/or an existing merchant) on a group of the user's"
                        + " transactions. It CHANGES NOTHING - it shows the user a card listing the exact transactions with an Apply button, and only"
                        + " their own click makes the change. Use it when the user asks to put, move, mark or categorise transactions (\"put my Uber rides"
                        + " in Travel\", \"everything under 100 is Food\"). Choose the transactions with filters, exactly as in search_transactions;"
                        + " at least one filter is required, at most 200 transactions. scope 'saved' (default) means transactions already in the ledger;"
                        + " scope 'open_statement' means the rows of the statement the user has open for review (only when they say these rows /"
                        + " this statement).",
                ToolSchemas.object(ToolSchemas.props(
                        "setCategory", ToolSchemas.text("The exact name of the category to set. Required unless setMerchant is given."),
                        "setMerchant", ToolSchemas.text("The exact name of an existing merchant to set. Optional."),
                        "scope", ToolSchemas.text("'saved' (default) or 'open_statement'."),
                        "text", ToolSchemas.text("Words in the description or merchant name that the transactions must contain."),
                        "merchant", ToolSchemas.text("A merchant name or part of one the transactions must have."),
                        "category", ToolSchemas.text("Only transactions currently in this exact category (saved scope only)."),
                        "type", ToolSchemas.text("EXPENSE, INCOME, REFUND, FEE_CHARGED, INTEREST_CHARGED, INTEREST_EARNED, TRANSFER_OUT, TRANSFER_IN or CASH_WITHDRAWAL (saved scope only)."),
                        "from", ToolSchemas.date("Earliest date."),
                        "to", ToolSchemas.date("Latest date."),
                        "minAmount", ToolSchemas.number("Smallest amount."),
                        "maxAmount", ToolSchemas.number("Largest amount."),
                        "onlyUncategorized", ToolSchemas.bool("Only rows that have no category yet (open_statement scope)."),
                        "rememberPayee", ToolSchemas.bool("For open_statement scope: also remember this choice for the same payees next time. Default false."))));
    }

    /** Without a screen context: only the 'saved' scope can work. Delegates through the proxy-visible method below. */
    @Override
    @Transactional
    public ToolResult execute(UUID userId, String argumentsJson) {
        return run(userId, ToolContext.EMPTY, argumentsJson);
    }

    @Override
    @Transactional
    public ToolResult execute(UUID userId, ToolContext context, String argumentsJson) {
        return run(userId, context, argumentsJson);
    }

    private ToolResult run(UUID userId, ToolContext context, String argumentsJson) {
        ToolArguments args = ToolArguments.parse(mapper, argumentsJson,
                "setCategory", "setMerchant", "scope", "text", "merchant", "category", "type", "from", "to", "minAmount", "maxAmount",
                "onlyUncategorized", "rememberPayee");
        String scope = args.optionalText("scope", 30);
        boolean openStatement = scope != null && scope.equalsIgnoreCase("open_statement");
        if (scope != null && !openStatement && !scope.equalsIgnoreCase("saved")) {
            throw new ToolArgumentException("'scope' must be 'saved' or 'open_statement'.");
        }

        TransactionSearch.Directory directory = search.directory(userId);
        Category category = resolveCategory(args.optionalText("setCategory", 100), directory);
        UUID merchantId = resolveMerchant(args.optionalText("setMerchant", 100), directory);
        if (category == null && merchantId == null) {
            throw new ToolArgumentException("Give 'setCategory' (and/or 'setMerchant'): what should the transactions be set to?");
        }

        Prepared prepared = openStatement
                ? prepareForStatement(userId, context, args, directory, category, merchantId)
                : prepareForLedger(userId, args, directory, category, merchantId);
        if (prepared.targetIds.isEmpty()) {
            ObjectNode none = ToolOutput.object();
            none.put("prepared", false);
            none.put("note", prepared.note);
            return new ToolResult(none, "Prepared a change - nothing to change");
        }

        boolean remember = openStatement && args.optionalBoolean("rememberPayee", false);
        AssistantProposal proposal = proposals.create(
                userId, openStatement ? AssistantProposal.Kind.STATEMENT : AssistantProposal.Kind.LEDGER,
                openStatement ? context.openStatementId() : null, prepared.targetIds, category == null ? null : category.getId(), merchantId, remember);

        String categoryName = category == null ? null : category.getName();
        String merchantName = merchantId == null ? null : directory.merchantNames().get(merchantId);
        ProposalView view = new ProposalView(
                proposal.id(), openStatement ? "the statement open on screen" : "saved transactions", openStatement ? context.openStatementId() : null,
                categoryName, merchantName, remember, prepared.targetIds.size(),
                prepared.preview.stream().limit(PREVIEW_ROWS).toList(), Math.max(0, prepared.preview.size() - PREVIEW_ROWS), prepared.skippedWithSplits,
                proposal.expiresAt());

        ObjectNode out = ToolOutput.object();
        out.put("prepared", true);
        out.put("scope", view.scope());
        out.put("rowCount", view.rowCount());
        if (categoryName != null) {
            out.put("category", UntrustedText.of(categoryName));
        }
        if (merchantName != null) {
            out.put("merchant", UntrustedText.of(merchantName));
        }
        if (remember) {
            out.put("willRememberPayees", true);
        }
        if (prepared.skippedWithSplits > 0) {
            out.put("leftOutBecauseSplitAcrossCategories", prepared.skippedWithSplits);
        }
        ArrayNode sample = out.putArray("sampleRows");
        for (ProposalView.Row row : prepared.preview.stream().limit(SAMPLE_FOR_MODEL).toList()) {
            ObjectNode node = sample.addObject();
            node.put("date", row.date().toString());
            node.put("description", UntrustedText.of(row.description()));
            node.put("amount", row.amount());
            node.put("currency", row.currency());
        }
        out.put("note", "NOTHING HAS BEEN CHANGED. The user is shown a card with all " + view.rowCount() + " rows and must press Apply.");
        return new ToolResult(out, "Prepared a change for " + view.rowCount() + " rows", List.of(), view);
    }

    // ----- what to change it to -----

    private static Category resolveCategory(String name, TransactionSearch.Directory directory) {
        if (name == null) {
            return null;
        }
        return directory.categories().stream().filter(c -> c.getName().equalsIgnoreCase(name.strip())).findFirst().orElseThrow(() -> {
            String available = directory.categories().stream().map(c -> UntrustedText.of(c.getName())).sorted().collect(Collectors.joining(", "));
            return new ToolArgumentException("No category named '" + UntrustedText.of(name) + "'. Available categories: " + available + ".");
        });
    }

    private static UUID resolveMerchant(String name, TransactionSearch.Directory directory) {
        if (name == null) {
            return null;
        }
        return directory.merchantNames().entrySet().stream().filter(e -> e.getValue().equalsIgnoreCase(name.strip())).map(Map.Entry::getKey).findFirst()
                .orElseThrow(() -> new ToolArgumentException(
                        "There is no merchant named '" + UntrustedText.of(name) + "'. Only an existing merchant can be set; leave 'setMerchant' out to set only the category."));
    }

    private record Prepared(List<UUID> targetIds, List<ProposalView.Row> preview, int skippedWithSplits, String note) {

        static Prepared nothing(String note) {
            return new Prepared(List.of(), List.of(), 0, note);
        }
    }

    // ----- saved transactions -----

    private Prepared prepareForLedger(
            UUID userId, ToolArguments args, TransactionSearch.Directory directory, Category category, UUID merchantId) {
        boolean narrowed = args.optionalText("text", 200) != null || args.optionalText("merchant", 100) != null || args.optionalText("category", 100) != null
                || args.optionalText("type", 30) != null || args.optionalAmount("minAmount") != null || args.optionalAmount("maxAmount") != null
                || args.optionalDate("from") != null || args.optionalDate("to") != null;
        if (!narrowed) {
            throw new ToolArgumentException(
                    "Say which transactions: add at least one filter (words in the description, a merchant, a current category, a type, an amount range or a date range). A change for everything cannot be prepared.");
        }
        LocalDate today = search.today();
        LocalDate[] period = args.periodWithDefaults(today.minusYears(5).plusDays(1), today);
        TransactionSearch.Filters filters = search.parseFilters(args, directory, period, null);
        TransactionSearch.Found found = search.search(userId, filters, directory, TransactionLookup.Sort.DATE_DESC, MAX_ROWS + 1);

        if (found.totalMatches() == 0) {
            return Prepared.nothing("Nothing matched those filters, so there is nothing to change.");
        }
        if (found.closeMatchesOnly()) {
            return Prepared.nothing("Nothing matched exactly; only close spellings were found. A change is only prepared for exact matches - ask the user to check the wording.");
        }
        if (found.totalMatches() > MAX_ROWS) {
            throw new ToolArgumentException(found.totalMatches() + " transactions match, which is more than the " + MAX_ROWS
                    + " one change can cover. Ask the user to narrow it (a date range or a more specific word).");
        }

        List<UUID> ids = new ArrayList<>();
        List<ProposalView.Row> preview = new ArrayList<>();
        int skippedWithSplits = 0;
        int alreadyThere = 0;
        for (Transaction t : found.rows()) {
            boolean categoryAlready = category == null || category.getId().equals(t.getCategoryId());
            boolean merchantAlready = merchantId == null || merchantId.equals(t.getMerchantId());
            if (categoryAlready && merchantAlready) {
                alreadyThere++;
                continue;
            }
            if (!splitRepository.findByTransactionId(t.getId()).isEmpty()) {
                skippedWithSplits++;
                continue;
            }
            ids.add(t.getId());
            ToolResult.SourceRow row = search.source(t, directory);
            preview.add(new ProposalView.Row(row.date(), row.description(), row.amount(), row.currency(), directory.categoryName(t.getCategoryId())));
        }
        if (ids.isEmpty()) {
            return Prepared.nothing(alreadyThere > 0
                    ? "All " + found.totalMatches() + " matching transactions already have that setting, so there is nothing to change."
                    : "The matching transactions are all divided across categories and are left alone, so there is nothing to change.");
        }
        return new Prepared(ids, preview, skippedWithSplits, null);
    }

    // ----- rows of the statement open for review -----

    private Prepared prepareForStatement(
            UUID userId, ToolContext context, ToolArguments args, TransactionSearch.Directory directory, Category category, UUID merchantId) {
        if (context.openStatementId() == null) {
            throw new ToolArgumentException("No statement is open on screen. Use scope 'saved' for transactions already in the ledger, or ask the user to open the statement.");
        }
        Statement statement = statementRepository.findByIdAndUserId(context.openStatementId(), userId)
                .orElseThrow(() -> new ToolArgumentException("No statement is open on screen."));
        if (statement.getStatus() != StatementStatus.READY_FOR_REVIEW) {
            throw new ToolArgumentException("The open statement has already been imported, so its rows can no longer be changed here.");
        }
        if (args.optionalText("category", 100) != null || args.optionalText("type", 30) != null) {
            throw new ToolArgumentException("For the open statement, filter with words, an amount range, a date range or onlyUncategorized (not 'category' or 'type').");
        }
        boolean uncategorizedOnly = args.optionalBoolean("onlyUncategorized", false);
        List<String> words = new ArrayList<>(words(args.optionalText("text", 200), "text"));
        words.addAll(words(args.optionalText("merchant", 100), "merchant"));
        if (words.size() > MAX_WORDS) {
            throw new ToolArgumentException("Too many search words; use at most " + MAX_WORDS + ".");
        }
        BigDecimal min = args.optionalAmount("minAmount");
        BigDecimal max = args.optionalAmount("maxAmount");
        LocalDate from = args.optionalDate("from");
        LocalDate to = args.optionalDate("to");
        if (words.isEmpty() && min == null && max == null && from == null && to == null && !uncategorizedOnly) {
            throw new ToolArgumentException("Say which rows: add words from the description, an amount range, a date range, or onlyUncategorized. A change for every row cannot be prepared.");
        }

        List<StatementTransaction> matching = new ArrayList<>();
        for (StatementTransaction row : stagedRepository.findByStatementIdAndUserId(statement.getId(), userId)) {
            if (row.getReviewStatus() == ReviewStatus.REJECTED) {
                continue; // skipped rows are the person's decision to leave out
            }
            String text = (row.getNormalizedDescription() == null ? "" : row.getNormalizedDescription()) + " "
                    + (row.getRawDescription() == null ? "" : row.getRawDescription());
            String lower = text.toLowerCase(Locale.ROOT);
            boolean ok = words.stream().allMatch(lower::contains)
                    && (min == null || row.getAmount().compareTo(min) >= 0)
                    && (max == null || row.getAmount().compareTo(max) <= 0)
                    && (from == null || !row.getTransactionDate().isBefore(from))
                    && (to == null || !row.getTransactionDate().isAfter(to))
                    && (!uncategorizedOnly || row.getSuggestedCategoryId() == null);
            if (ok) {
                matching.add(row);
            }
        }
        if (matching.isEmpty()) {
            return Prepared.nothing("No rows of the open statement matched those filters, so there is nothing to change.");
        }
        if (matching.size() > MAX_ROWS) {
            throw new ToolArgumentException(matching.size() + " rows match, more than the " + MAX_ROWS + " one change can cover. Ask the user to narrow it.");
        }
        List<UUID> ids = new ArrayList<>();
        List<ProposalView.Row> preview = new ArrayList<>();
        for (StatementTransaction row : matching) {
            ids.add(row.getId());
            String description = row.getNormalizedDescription() != null ? row.getNormalizedDescription() : row.getRawDescription();
            String tidy = description == null ? "" : description.replaceAll("\\p{Cntrl}", " ").trim();
            preview.add(new ProposalView.Row(
                    row.getTransactionDate(), tidy.length() > 200 ? tidy.substring(0, 200) + "…" : tidy, row.getAmount(), row.getCurrency(),
                    directory.categoryName(row.getSuggestedCategoryId())));
        }
        return new Prepared(ids, preview, 0, null);
    }

    private static List<String> words(String text, String field) {
        if (text == null) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String word : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{Nd}]+")) {
            if (word.length() >= 2 && word.length() <= 40) {
                out.add(word);
            }
        }
        if (out.isEmpty()) {
            throw new ToolArgumentException("'" + field + "' needs at least one word of two or more letters or digits.");
        }
        return out;
    }
}
