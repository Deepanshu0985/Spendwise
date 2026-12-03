package com.finance.application.balance;

import com.finance.application.balance.BalanceOverview.AccountView;
import com.finance.application.balance.BalanceOverview.CurrencyTotals;
import com.finance.application.balance.BalanceOverview.MonthPoint;
import com.finance.application.balance.BalanceOverview.Standing;
import com.finance.application.exception.ApiError;
import com.finance.application.exception.DomainValidationException;
import com.finance.domain.account.Account;
import com.finance.domain.account.AccountRepository;
import com.finance.domain.balance.AccountBalanceCalculator;
import com.finance.domain.balance.AccountBalanceCalculator.MonthFigures;
import com.finance.domain.balance.AccountFlowRepository;
import com.finance.domain.balance.DayFlow;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

@Service
public class BalanceServiceImpl implements BalanceService {

    private static final int MAX_MONTHS_BACK = 60;

    private final AccountRepository accountRepository;
    private final AccountFlowRepository flowRepository;
    private final Clock clock;

    public BalanceServiceImpl(AccountRepository accountRepository, AccountFlowRepository flowRepository, Clock clock) {
        this.accountRepository = accountRepository;
        this.flowRepository = flowRepository;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public BalanceOverview overview(UUID userId, YearMonth requested) {
        YearMonth thisMonth = YearMonth.now(clock);
        YearMonth month = requested == null ? thisMonth : requested;
        if (month.isAfter(thisMonth) || month.isBefore(thisMonth.minusMonths(MAX_MONTHS_BACK))) {
            throw new DomainValidationException(
                    "One or more fields are invalid.",
                    List.of(new ApiError.Detail("month", "must be this month or up to " + MAX_MONTHS_BACK + " months earlier")));
        }
        List<Account> accounts = accountRepository.findByUserIdOrderByCreatedAtDesc(userId).stream().filter(Account::isActive)
                .sorted(Comparator.comparing(Account::getAccountType).thenComparing(Account::getName, String.CASE_INSENSITIVE_ORDER)).toList();

        YearMonth firstMonth = month.minusMonths(TREND_MONTHS - 1);
        LocalDate today = LocalDate.now(clock);
        List<DayFlow> flows = flowsFor(userId, accounts, firstMonth.atDay(1), month.atEndOfMonth().isAfter(today) ? month.atEndOfMonth() : today);

        List<AccountView> views = new ArrayList<>();
        for (Account account : accounts) {
            MonthFigures selected = AccountBalanceCalculator.month(account, month, flows);
            List<MonthPoint> trend = new ArrayList<>();
            for (YearMonth m = firstMonth; !m.isAfter(month); m = m.plusMonths(1)) {
                MonthFigures figures = m.equals(month) ? selected : AccountBalanceCalculator.month(account, m, flows);
                trend.add(new MonthPoint(m, money(figures.spent()), money(figures.closing())));
            }
            BigDecimal current = money(AccountBalanceCalculator.balanceAtEndOf(account, today, flows));
            BigDecimal closing = money(selected.closing());
            BigDecimal limit = money(account.getCreditLimit());
            views.add(new AccountView(
                    account.getId(), account.getName(), account.getAccountType(), account.getInstitutionName(), account.getLast4(), account.getCurrency(),
                    account.hasBalance(), account.getBalanceAsOf(), current, money(selected.opening()), closing, money(selected.moneyIn()),
                    money(selected.moneyOut()), money(selected.spent()), money(selected.cardPayments()), limit,
                    available(account, closing, limit), AccountBalanceCalculator.utilizationPercent(closing, limit), trend));
        }
        return new BalanceOverview(month, views, totals(views), BalanceHighlights.find(views));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, Standing> standings(UUID userId) {
        List<Account> accounts = accountRepository.findByUserIdOrderByCreatedAtDesc(userId);
        LocalDate today = LocalDate.now(clock);
        List<DayFlow> flows = flowsFor(userId, accounts, today, today);
        Map<UUID, Standing> result = new HashMap<>();
        for (Account account : accounts) {
            BigDecimal current = money(AccountBalanceCalculator.balanceAtEndOf(account, today, flows));
            BigDecimal limit = money(account.getCreditLimit());
            result.put(account.getId(), new Standing(current, available(account, current, limit), AccountBalanceCalculator.utilizationPercent(current, limit)));
        }
        return result;
    }

    /** One grouped read covering every date any balance needs: from the earliest anchor or window start to the latest of today, the window end and any anchor. */
    private List<DayFlow> flowsFor(UUID userId, List<Account> accounts, LocalDate windowStart, LocalDate windowEnd) {
        LocalDate from = windowStart;
        LocalDate to = windowEnd;
        for (Account account : accounts) {
            if (account.hasBalance()) {
                from = account.getBalanceAsOf().isBefore(from) ? account.getBalanceAsOf() : from;
                to = account.getBalanceAsOf().isAfter(to) ? account.getBalanceAsOf() : to;
            }
        }
        return flowRepository.dayFlows(userId, from, to);
    }

    private static BigDecimal available(Account account, BigDecimal owed, BigDecimal limit) {
        if (!account.isCreditCard() || owed == null || limit == null) {
            return null;
        }
        return limit.subtract(owed).setScale(2, RoundingMode.HALF_UP);
    }

    private static List<CurrencyTotals> totals(List<AccountView> views) {
        Map<String, List<AccountView>> byCurrency = new TreeMap<>();
        views.forEach(v -> byCurrency.computeIfAbsent(v.currency(), c -> new ArrayList<>()).add(v));
        List<CurrencyTotals> result = new ArrayList<>();
        byCurrency.forEach((currency, group) -> {
            BigDecimal inAccounts = BigDecimal.ZERO;
            BigDecimal owed = BigDecimal.ZERO;
            BigDecimal limits = BigDecimal.ZERO;
            BigDecimal owedOnLimitedCards = BigDecimal.ZERO;
            BigDecimal spent = BigDecimal.ZERO;
            int without = 0;
            for (AccountView v : group) {
                spent = spent.add(v.spent());
                if (!v.hasBalance()) {
                    without++;
                    continue;
                }
                if (v.accountType() == com.finance.domain.account.AccountType.CREDIT_CARD) {
                    owed = owed.add(v.closing());
                    if (v.creditLimit() != null) {
                        limits = limits.add(v.creditLimit());
                        owedOnLimitedCards = owedOnLimitedCards.add(v.closing().max(BigDecimal.ZERO));
                    }
                } else {
                    inAccounts = inAccounts.add(v.closing());
                }
            }
            result.add(new CurrencyTotals(
                    currency, inAccounts.setScale(2, RoundingMode.HALF_UP), owed.setScale(2, RoundingMode.HALF_UP),
                    inAccounts.subtract(owed).setScale(2, RoundingMode.HALF_UP), limits.signum() > 0 ? limits.setScale(2, RoundingMode.HALF_UP) : null,
                    AccountBalanceCalculator.utilizationPercent(owedOnLimitedCards, limits), spent.setScale(2, RoundingMode.HALF_UP), without));
        });
        return result;
    }

    private static BigDecimal money(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }
}
