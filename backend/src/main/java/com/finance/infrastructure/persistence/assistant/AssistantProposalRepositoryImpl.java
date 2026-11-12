package com.finance.infrastructure.persistence.assistant;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finance.domain.assistant.AssistantProposal;
import com.finance.domain.assistant.AssistantProposalRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Plain SQL on purpose: claiming a proposal is one conditional UPDATE, which is what makes "apply once" race-free. */
@Repository
public class AssistantProposalRepositoryImpl implements AssistantProposalRepository {

    private static final String COLUMNS =
            "id, user_id, kind, statement_id, target_ids::text as target_ids, category_id, merchant_id, remember_payee, status, created_at, expires_at";

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public AssistantProposalRepositoryImpl(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    @Override
    public void save(AssistantProposal p) {
        try {
            jdbc.update(
                    "insert into assistant_proposals (id, user_id, kind, statement_id, target_ids, row_count, category_id, merchant_id, "
                            + "remember_payee, status, created_at, expires_at) values (?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?, ?, ?, ?)",
                    p.id(), p.userId(), p.kind().name(), p.statementId(), mapper.writeValueAsString(p.targetIds()), p.targetIds().size(),
                    p.categoryId(), p.merchantId(), p.rememberPayee(), p.status().name(), Timestamp.from(p.createdAt()), Timestamp.from(p.expiresAt()));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not store the proposal", e);
        }
    }

    @Override
    public Optional<AssistantProposal> findByIdAndUserId(UUID id, UUID userId) {
        return jdbc.query("select " + COLUMNS + " from assistant_proposals where id = ? and user_id = ?", rowMapper(), id, userId).stream().findFirst();
    }

    @Override
    public Optional<AssistantProposal> claimPending(UUID id, UUID userId, Instant now) {
        return jdbc.query(
                        "update assistant_proposals set status = 'APPLIED', resolved_at = ? where id = ? and user_id = ? and status = 'PENDING' "
                                + "and expires_at > ? returning " + COLUMNS,
                        rowMapper(), Timestamp.from(now), id, userId, Timestamp.from(now))
                .stream().findFirst();
    }

    @Override
    public boolean cancelPending(UUID id, UUID userId, Instant now) {
        return jdbc.update(
                "update assistant_proposals set status = 'CANCELLED', resolved_at = ? where id = ? and user_id = ? and status = 'PENDING'",
                Timestamp.from(now), id, userId) == 1;
    }

    @Override
    public int cancelAllPending(UUID userId, Instant now) {
        return jdbc.update(
                "update assistant_proposals set status = 'CANCELLED', resolved_at = ? where user_id = ? and status = 'PENDING'",
                Timestamp.from(now), userId);
    }

    private RowMapper<AssistantProposal> rowMapper() {
        return (rs, rowNum) -> {
            try {
                List<UUID> ids = mapper.readValue(rs.getString("target_ids"), new TypeReference<List<UUID>>() { });
                return new AssistantProposal(
                        rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class),
                        AssistantProposal.Kind.valueOf(rs.getString("kind")), rs.getObject("statement_id", UUID.class), ids,
                        rs.getObject("category_id", UUID.class), rs.getObject("merchant_id", UUID.class), rs.getBoolean("remember_payee"),
                        AssistantProposal.Status.valueOf(rs.getString("status")),
                        rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("expires_at").toInstant());
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Could not read the proposal's rows", e);
            }
        };
    }
}
