package com.finance.domain.balance;

import com.finance.domain.transaction.TransactionType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** The total of one transaction type on one account on one day (confirmed, resolved-type transactions only). */
public record DayFlow(UUID accountId, LocalDate date, TransactionType type, BigDecimal total) {
}
