package com.finance.application.balance;

import java.time.YearMonth;
import java.util.Map;
import java.util.UUID;

public interface BalanceService {

    /** The months of history shown under each account. */
    int TREND_MONTHS = 6;

    /** One month (null means the current one) of every active account's balances, flows and spending, with totals per currency and anything worth a look. */
    BalanceOverview overview(UUID userId, YearMonth month);

    /** Where each account stands today (current balance or amount owed, available credit, utilisation), by account id. */
    Map<UUID, BalanceOverview.Standing> standings(UUID userId);
}
