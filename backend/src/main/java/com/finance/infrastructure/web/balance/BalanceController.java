package com.finance.infrastructure.web.balance;

import com.finance.application.balance.BalanceOverview;
import com.finance.application.balance.BalanceService;
import com.finance.infrastructure.tenancy.TenantContext;
import com.finance.infrastructure.web.common.ApiResponse;
import com.finance.infrastructure.web.common.CurrentUserGuard;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;

/** The Balances tab: one month of every account's money. Read-only; every figure is computed from the person's own data. */
@RestController
@RequestMapping("/api/v1/balances")
public class BalanceController {

    private final BalanceService balanceService;
    private final TenantContext tenantContext;

    public BalanceController(BalanceService balanceService, TenantContext tenantContext) {
        this.balanceService = balanceService;
        this.tenantContext = tenantContext;
    }

    /** month is yyyy-MM and defaults to the current month; later months are refused. */
    @GetMapping
    public ApiResponse<BalanceOverview> overview(@RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth month) {
        return ApiResponse.of(balanceService.overview(CurrentUserGuard.require(tenantContext), month));
    }
}
