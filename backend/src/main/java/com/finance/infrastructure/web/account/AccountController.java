package com.finance.infrastructure.web.account;

import com.finance.application.account.AccountService;
import com.finance.application.account.CreateAccountCommand;
import com.finance.application.account.UpdateAccountCommand;
import com.finance.application.balance.BalanceOverview;
import com.finance.application.balance.BalanceService;
import com.finance.infrastructure.tenancy.TenantContext;
import com.finance.infrastructure.web.common.ApiResponse;
import com.finance.infrastructure.web.common.CurrentUserGuard;
import com.finance.domain.account.Account;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/accounts")
public class AccountController {

    private final AccountService accountService;
    private final BalanceService balanceService;
    private final TenantContext tenantContext;

    public AccountController(AccountService accountService, BalanceService balanceService, TenantContext tenantContext) {
        this.accountService = accountService;
        this.balanceService = balanceService;
        this.tenantContext = tenantContext;
    }

    @PostMapping
    public ApiResponse<AccountResponse> create(@Valid @RequestBody CreateAccountRequest request) {
        UUID userId = CurrentUserGuard.require(tenantContext);
        Account account = accountService.create(
                userId,
                new CreateAccountCommand(
                        request.name(), request.accountType(), request.institutionName(), request.last4(), request.currency(),
                        request.currentBalance(), request.balanceAsOf(), request.creditLimit()));
        return ApiResponse.of(withStanding(userId, account));
    }

    @GetMapping
    public ApiResponse<List<AccountResponse>> list() {
        UUID userId = CurrentUserGuard.require(tenantContext);
        Map<UUID, BalanceOverview.Standing> standings = balanceService.standings(userId);
        List<AccountResponse> accounts = accountService.listForUser(userId).stream()
                .map(account -> AccountResponse.from(account, standings.get(account.getId())))
                .toList();
        return ApiResponse.of(accounts);
    }

    @GetMapping("/{id}")
    public ApiResponse<AccountResponse> get(@PathVariable UUID id) {
        UUID userId = CurrentUserGuard.require(tenantContext);
        return ApiResponse.of(withStanding(userId, accountService.getOwned(userId, id)));
    }

    @PutMapping("/{id}")
    public ApiResponse<AccountResponse> update(@PathVariable UUID id, @Valid @RequestBody UpdateAccountRequest request) {
        UUID userId = CurrentUserGuard.require(tenantContext);
        Account account = accountService.update(
                userId, id,
                new UpdateAccountCommand(
                        request.name(), request.institutionName(), request.last4(), request.currentBalance(), request.balanceAsOf(),
                        request.creditLimit(), request.removeCreditLimit()));
        return ApiResponse.of(withStanding(userId, account));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deactivate(@PathVariable UUID id) {
        accountService.deactivate(CurrentUserGuard.require(tenantContext), id);
        return ResponseEntity.noContent().build();
    }

    private AccountResponse withStanding(UUID userId, Account account) {
        return AccountResponse.from(account, balanceService.standings(userId).get(account.getId()));
    }
}
