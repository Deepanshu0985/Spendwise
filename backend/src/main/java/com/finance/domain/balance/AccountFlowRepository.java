package com.finance.domain.balance;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Port - implemented by infrastructure.persistence.balance.AccountFlowRepositoryImpl. */
public interface AccountFlowRepository {

    /**
     * Every confirmed transaction of a resolved type between the two dates (inclusive), totalled per account, day and type.
     * Small by construction (a handful of rows per account per active day), so a balance never needs the transactions themselves.
     */
    List<DayFlow> dayFlows(UUID userId, LocalDate from, LocalDate to);
}
