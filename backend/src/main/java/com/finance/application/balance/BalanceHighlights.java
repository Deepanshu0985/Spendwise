package com.finance.application.balance;

import com.finance.application.balance.BalanceOverview.AccountView;
import com.finance.application.balance.BalanceOverview.Highlight;
import com.finance.application.balance.BalanceOverview.MonthPoint;
import com.finance.domain.account.AccountType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The things worth a look, found by fixed rules over the month's figures - deterministic, no model, so each one can be checked
 * against the numbers on the same screen. Thresholds are deliberately round and few.
 */
final class BalanceHighlights {

    static final BigDecimal NEAR_LIMIT_PERCENT = BigDecimal.valueOf(80);
    static final BigDecimal OVER_LIMIT_PERCENT = BigDecimal.valueOf(100);
    static final BigDecimal CARD_SPEND_UP_PERCENT = BigDecimal.valueOf(25);
    static final BigDecimal BALANCE_DOWN_PERCENT = BigDecimal.valueOf(20);
    static final BigDecimal CONCENTRATION_PERCENT = BigDecimal.valueOf(60);
    /** Changes smaller than this (in the account's own currency) are noise, not news. */
    static final BigDecimal MEANINGFUL_AMOUNT = BigDecimal.valueOf(500);

    private BalanceHighlights() {
    }

    static List<Highlight> find(List<AccountView> accounts) {
        List<Highlight> found = new ArrayList<>();
        for (AccountView a : accounts) {
            boolean card = a.accountType() == AccountType.CREDIT_CARD;
            if (!a.hasBalance()) {
                found.add(new Highlight("NO_BALANCE", "NOTE", a.id(), a.name(), a.currency(), null, null, null));
                continue;
            }
            if (card) {
                if (a.utilizationPercent() != null && a.utilizationPercent().compareTo(OVER_LIMIT_PERCENT) >= 0) {
                    found.add(new Highlight("CARD_OVER_LIMIT", "ALERT", a.id(), a.name(), a.currency(), a.closing(), a.creditLimit(), a.utilizationPercent()));
                } else if (a.utilizationPercent() != null && a.utilizationPercent().compareTo(NEAR_LIMIT_PERCENT) >= 0) {
                    found.add(new Highlight("CARD_NEAR_LIMIT", "WARN", a.id(), a.name(), a.currency(), a.closing(), a.creditLimit(), a.utilizationPercent()));
                }
            } else if (a.closing().signum() < 0) {
                found.add(new Highlight("OVERDRAWN", "ALERT", a.id(), a.name(), a.currency(), a.closing(), null, null));
            } else if (a.opening() != null && a.opening().signum() > 0) {
                BigDecimal drop = a.opening().subtract(a.closing());
                BigDecimal percent = drop.multiply(BigDecimal.valueOf(100)).divide(a.opening(), 1, RoundingMode.HALF_UP);
                if (drop.compareTo(MEANINGFUL_AMOUNT) >= 0 && percent.compareTo(BALANCE_DOWN_PERCENT) >= 0) {
                    found.add(new Highlight("BALANCE_DOWN", "WARN", a.id(), a.name(), a.currency(), a.opening(), a.closing(), percent));
                }
            }
            if (card) {
                BigDecimal previous = previousMonthSpent(a);
                if (previous != null && previous.signum() > 0 && a.spent().compareTo(MEANINGFUL_AMOUNT) >= 0) {
                    BigDecimal percent = a.spent().subtract(previous).multiply(BigDecimal.valueOf(100)).divide(previous, 1, RoundingMode.HALF_UP);
                    if (percent.compareTo(CARD_SPEND_UP_PERCENT) >= 0) {
                        found.add(new Highlight("CARD_SPEND_UP", "NOTE", a.id(), a.name(), a.currency(), a.spent(), previous, percent));
                    }
                }
            }
        }
        // One account carrying most of the month's spending, per currency, when there is more than one account to compare.
        Map<String, List<AccountView>> byCurrency = accounts.stream().collect(Collectors.groupingBy(AccountView::currency));
        byCurrency.forEach((currency, group) -> {
            BigDecimal total = group.stream().map(AccountView::spent).filter(s -> s.signum() > 0).reduce(BigDecimal.ZERO, BigDecimal::add);
            if (group.size() < 2 || total.compareTo(MEANINGFUL_AMOUNT) < 0) {
                return;
            }
            for (AccountView a : group) {
                if (a.spent().signum() <= 0) {
                    continue;
                }
                BigDecimal share = a.spent().multiply(BigDecimal.valueOf(100)).divide(total, 1, RoundingMode.HALF_UP);
                if (share.compareTo(CONCENTRATION_PERCENT) >= 0) {
                    found.add(new Highlight("SPEND_CONCENTRATION", "NOTE", a.id(), a.name(), currency, a.spent(), total, share));
                }
            }
        });
        found.sort((x, y) -> rank(x.severity()) - rank(y.severity()));
        return found;
    }

    private static BigDecimal previousMonthSpent(AccountView a) {
        List<MonthPoint> trend = a.trend();
        return trend.size() >= 2 ? trend.get(trend.size() - 2).spent() : null;
    }

    private static int rank(String severity) {
        return switch (severity) {
            case "ALERT" -> 0;
            case "WARN" -> 1;
            default -> 2;
        };
    }
}
