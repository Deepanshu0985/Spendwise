package com.finance.infrastructure.web.account;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

/** accountType and currency are immutable after creation - changing either would
 * put existing transaction history and analytics in an inconsistent state. Balance and limit fields left out stay as they were. */
public record UpdateAccountRequest(
        @NotBlank @Size(max = 255) String name,
        @Size(max = 255) String institutionName,
        @Size(max = 4) String last4,
        @Digits(integer = 13, fraction = 2) BigDecimal currentBalance,
        LocalDate balanceAsOf,
        @DecimalMin("0.01") @Digits(integer = 13, fraction = 2) BigDecimal creditLimit,
        boolean removeCreditLimit) {
}
