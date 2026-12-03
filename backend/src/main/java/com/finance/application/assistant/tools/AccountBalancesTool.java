package com.finance.application.assistant.tools;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.finance.application.ai.ToolSpec;
import com.finance.application.ai.UntrustedText;
import com.finance.application.assistant.AssistantTool;
import com.finance.application.assistant.ToolArgumentException;
import com.finance.application.assistant.ToolArguments;
import com.finance.application.assistant.ToolResult;
import com.finance.application.balance.BalanceOverview;
import com.finance.application.balance.BalanceOverview.AccountView;
import com.finance.application.balance.BalanceService;
import com.finance.application.exception.DomainValidationException;
import com.finance.domain.account.AccountType;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.UUID;

/** Balances, amounts owed on cards, credit limits and per-account spending: the same figures as the Balances tab. */
@Component
public class AccountBalancesTool implements AssistantTool {

    private final BalanceService balanceService;
    private final ObjectMapper mapper;

    public AccountBalancesTool(BalanceService balanceService, ObjectMapper mapper) {
        this.balanceService = balanceService;
        this.mapper = mapper;
    }

    @Override
    public ToolSpec spec() {
        return new ToolSpec("account_balances",
                "The user's accounts with their balance (money in a bank, cash or wallet account; the amount OWED on a credit card), credit"
                        + " limit, available credit and how much of the limit is used, plus what was spent from each account in a month and the"
                        + " month's opening and closing balance. Use it for \"how much is in my HDFC account\", \"how much do I owe on my card\","
                        + " \"which account did I spend the most from\". An account whose balance was never entered has none: say so.",
                ToolSchemas.object(ToolSchemas.props(
                        "month", ToolSchemas.text("The month as yyyy-mm (default: this month). Not later than this month."),
                        "account", ToolSchemas.text("Only accounts whose name contains this text. Omit for all accounts."))));
    }

    @Override
    @Transactional(readOnly = true)
    public ToolResult execute(UUID userId, String argumentsJson) {
        ToolArguments args = ToolArguments.parse(mapper, argumentsJson, "month", "account");
        String monthText = args.optionalText("month", 7);
        String filter = args.optionalText("account", 100);
        YearMonth month = null;
        if (monthText != null) {
            try {
                month = YearMonth.parse(monthText);
            } catch (DateTimeParseException e) {
                throw new ToolArgumentException("'month' must be written yyyy-mm.");
            }
        }
        BalanceOverview overview;
        try {
            overview = balanceService.overview(userId, month);
        } catch (DomainValidationException e) {
            throw new ToolArgumentException("That month is not available: use this month or an earlier one, up to five years back.");
        }

        ObjectNode out = ToolOutput.object();
        out.put("month", overview.month().toString());
        ArrayNode list = out.putArray("accounts");
        for (AccountView a : overview.accounts()) {
            if (filter != null && !a.name().toLowerCase(Locale.ROOT).contains(filter.toLowerCase(Locale.ROOT))) {
                continue;
            }
            boolean card = a.accountType() == AccountType.CREDIT_CARD;
            ObjectNode node = list.addObject();
            node.put("name", UntrustedText.of(a.name()));
            node.put("type", a.accountType().name());
            node.put("currency", a.currency());
            node.put("balanceKnown", a.hasBalance());
            if (a.hasBalance()) {
                node.put(card ? "owedToday" : "balanceToday", ToolOutput.money(a.currentBalance()));
                node.put(card ? "owedAtMonthStart" : "balanceAtMonthStart", ToolOutput.money(a.opening()));
                node.put(card ? "owedAtMonthEnd" : "balanceAtMonthEnd", ToolOutput.money(a.closing()));
            }
            if (card && a.creditLimit() != null) {
                node.put("creditLimit", ToolOutput.money(a.creditLimit()));
                if (a.availableCredit() != null) {
                    node.put("availableCreditAtMonthEnd", ToolOutput.money(a.availableCredit()));
                }
                if (a.utilizationPercent() != null) {
                    node.put("percentOfLimitUsedAtMonthEnd", a.utilizationPercent());
                }
            }
            node.put("spentInMonth", ToolOutput.money(a.spent()));
            node.put("moneyInDuringMonth", ToolOutput.money(a.moneyIn()));
            node.put("moneyOutDuringMonth", ToolOutput.money(a.moneyOut()));
            if (card) {
                node.put("paymentsMadeToCardInMonth", ToolOutput.money(a.cardPayments()));
            }
        }
        ArrayNode totals = out.putArray("totalsByCurrency");
        overview.totals().forEach(t -> {
            ObjectNode node = totals.addObject();
            node.put("currency", t.currency());
            node.put("inAccountsAtMonthEnd", ToolOutput.money(t.inAccounts()));
            node.put("owedOnCardsAtMonthEnd", ToolOutput.money(t.cardOwed()));
            node.put("netPositionAtMonthEnd", ToolOutput.money(t.netPosition()));
            node.put("spentInMonth", ToolOutput.money(t.spent()));
            node.put("accountsWithoutABalance", t.accountsWithoutBalance());
        });
        if (list.isEmpty()) {
            out.put("note", "No accounts found.");
        }
        return new ToolResult(out, "Account balances, " + overview.month());
    }
}
