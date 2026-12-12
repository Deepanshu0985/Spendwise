package com.finance.application.account;

import com.finance.application.exception.ApiError;
import com.finance.application.exception.DomainValidationException;
import com.finance.application.exception.NotFoundException;
import com.finance.domain.account.Account;
import com.finance.domain.account.AccountRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Service
public class AccountServiceImpl implements AccountService {

    private final AccountRepository accountRepository;
    private final Clock clock;

    public AccountServiceImpl(AccountRepository accountRepository, Clock clock) {
        this.accountRepository = accountRepository;
        this.clock = clock;
    }

    @Override
    @Transactional
    public Account create(UUID userId, CreateAccountCommand command) {
        Account account = new Account(
                userId,
                command.name(),
                command.accountType(),
                command.institutionName(),
                command.last4(),
                command.currency().toUpperCase());
        applyBalance(account, command.currentBalance(), command.balanceAsOf());
        applyCreditLimit(account, command.creditLimit(), false);
        return accountRepository.save(account);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Account> listForUser(UUID userId) {
        return accountRepository.findByUserIdOrderByCreatedAtDesc(userId);
    }

    @Override
    @Transactional(readOnly = true)
    public Account getOwned(UUID userId, UUID accountId) {
        return findOwned(userId, accountId);
    }

    @Override
    @Transactional
    public Account update(UUID userId, UUID accountId, UpdateAccountCommand command) {
        Account account = findOwned(userId, accountId);
        account.update(command.name(), command.institutionName(), command.last4());
        applyBalance(account, command.currentBalance(), command.balanceAsOf());
        applyCreditLimit(account, command.creditLimit(), command.removeCreditLimit());
        return accountRepository.save(account);
    }

    @Override
    @Transactional
    public void deactivate(UUID userId, UUID accountId) {
        Account account = findOwned(userId, accountId);
        account.deactivate();
        accountRepository.save(account);
    }

    /** A balance restated, or first given: anchored to the date it was true (today unless the person says otherwise, never in the future). */
    private void applyBalance(Account account, BigDecimal balance, LocalDate asOf) {
        if (balance == null) {
            if (asOf != null) {
                throw invalid("balanceAsOf", "needs a balance to go with it");
            }
            return;
        }
        LocalDate date = asOf == null ? LocalDate.now(clock) : asOf;
        if (date.isAfter(LocalDate.now(clock))) {
            throw invalid("balanceAsOf", "cannot be in the future");
        }
        account.setBalance(balance, date);
    }

    private void applyCreditLimit(Account account, BigDecimal limit, boolean remove) {
        if (remove) {
            account.setCreditLimit(null);
            return;
        }
        if (limit == null) {
            return;
        }
        if (!account.isCreditCard()) {
            throw invalid("creditLimit", "only a credit card has a credit limit");
        }
        if (limit.signum() <= 0) {
            throw invalid("creditLimit", "must be more than zero");
        }
        account.setCreditLimit(limit);
    }

    private static DomainValidationException invalid(String field, String reason) {
        return new DomainValidationException("One or more fields are invalid.", List.of(new ApiError.Detail(field, reason)));
    }

    private Account findOwned(UUID userId, UUID accountId) {
        return accountRepository.findByIdAndUserId(accountId, userId)
                .orElseThrow(() -> new NotFoundException("Account not found."));
    }
}
