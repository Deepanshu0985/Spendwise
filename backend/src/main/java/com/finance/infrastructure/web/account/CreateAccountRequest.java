package com.finance.infrastructure.web.account;

import com.finance.domain.account.AccountType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

/** currentBalance (what is owed, for a credit card), balanceAsOf (today if left out) and creditLimit (cards only) are optional. */
public record CreateAccountRequest(
        @NotBlank @Size(max = 255) String name,
        @NotNull AccountType accountType,
        @Size(max = 255) String institutionName,
        @Size(max = 4) String last4,
        @NotBlank @Size(min = 3, max = 3) String currency,
        @Digits(integer = 13, fraction = 2) BigDecimal currentBalance,
        LocalDate balanceAsOf,
        @DecimalMin("0.01") @Digits(integer = 13, fraction = 2) BigDecimal creditLimit) {
}
