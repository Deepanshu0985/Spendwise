package com.finance.infrastructure.persistence.balance;

import com.finance.domain.balance.AccountFlowRepository;
import com.finance.domain.balance.DayFlow;
import com.finance.domain.transaction.TransactionType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Plain SQL: one grouped read, the same inclusion rules as analytics (confirmed, resolved type), on the request's own transaction. */
@Repository
public class AccountFlowRepositoryImpl implements AccountFlowRepository {

    private final JdbcTemplate jdbc;

    public AccountFlowRepositoryImpl(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<DayFlow> dayFlows(UUID userId, LocalDate from, LocalDate to) {
        // Explicit user_id filtering is defence in depth alongside row-level security.
        return jdbc.query(
                "select account_id, transaction_date, transaction_type, sum(amount) as total from transactions "
                        + "where user_id = ? and status = 'CONFIRMED' and transaction_type <> 'UNKNOWN' and transaction_date between ? and ? "
                        + "group by account_id, transaction_date, transaction_type",
                (rs, rowNum) -> new DayFlow(
                        rs.getObject("account_id", UUID.class), rs.getDate("transaction_date").toLocalDate(),
                        TransactionType.valueOf(rs.getString("transaction_type")), rs.getBigDecimal("total")),
                userId, java.sql.Date.valueOf(from), java.sql.Date.valueOf(to));
    }
}
