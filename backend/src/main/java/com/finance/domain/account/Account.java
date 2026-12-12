package com.finance.domain.account;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Pure business model - no persistence framework dependency; see infrastructure.persistence.account for the JPA mapping. */
public class Account {

    private final UUID id;
    private final UUID userId;
    private String name;
    private final AccountType accountType;
    private String institutionName;
    private String last4;
    private final String currency;
    private boolean active;
    private BigDecimal openingBalance;
    private LocalDate balanceAsOf;
    private BigDecimal creditLimit;
    private final Instant createdAt;
    private final Instant updatedAt;

    public Account(UUID userId, String name, AccountType accountType, String institutionName, String last4, String currency) {
        this(UUID.randomUUID(), userId, name, accountType, institutionName, last4, currency, true, null, null, null, null, null);
    }

    /** Reconstitution without balance fields (older callers): the account has no balance anchor and no credit limit. */
    public Account(
            UUID id, UUID userId, String name, AccountType accountType, String institutionName, String last4, String currency, boolean active,
            Instant createdAt, Instant updatedAt) {
        this(id, userId, name, accountType, institutionName, last4, currency, active, null, null, null, createdAt, updatedAt);
    }

    /** Reconstitution constructor - used by the persistence mapper to rebuild a domain object from a stored row. */
    public Account(
            UUID id,
            UUID userId,
            String name,
            AccountType accountType,
            String institutionName,
            String last4,
            String currency,
            boolean active,
            BigDecimal openingBalance,
            LocalDate balanceAsOf,
            BigDecimal creditLimit,
            Instant createdAt,
            Instant updatedAt) {
        this.id = id;
        this.userId = userId;
        this.name = name;
        this.accountType = accountType;
        this.institutionName = institutionName;
        this.last4 = last4;
        this.currency = currency;
        this.active = active;
        this.openingBalance = openingBalance;
        this.balanceAsOf = balanceAsOf;
        this.creditLimit = creditLimit;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public void update(String name, String institutionName, String last4) {
        this.name = name;
        this.institutionName = institutionName;
        this.last4 = last4;
    }

    /**
     * Records what the balance was on a date. For a credit card it is the amount owed on that date. Every confirmed transaction
     * dated after it moves the balance from there; ones on or before it are taken to be already in it.
     */
    public void setBalance(BigDecimal balance, LocalDate asOf) {
        this.openingBalance = balance;
        this.balanceAsOf = asOf;
    }

    public void setCreditLimit(BigDecimal creditLimit) {
        this.creditLimit = creditLimit;
    }

    public boolean isCreditCard() {
        return accountType == AccountType.CREDIT_CARD;
    }

    public boolean hasBalance() {
        return openingBalance != null && balanceAsOf != null;
    }

    public void deactivate() {
        this.active = false;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getName() {
        return name;
    }

    public AccountType getAccountType() {
        return accountType;
    }

    public String getInstitutionName() {
        return institutionName;
    }

    public String getLast4() {
        return last4;
    }

    public String getCurrency() {
        return currency;
    }

    public boolean isActive() {
        return active;
    }

    public BigDecimal getOpeningBalance() {
        return openingBalance;
    }

    public LocalDate getBalanceAsOf() {
        return balanceAsOf;
    }

    public BigDecimal getCreditLimit() {
        return creditLimit;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
