package com.finance.infrastructure.persistence.statement;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StatementTransactionJpaRepository extends JpaRepository<StatementTransactionJpaEntity, UUID> {

    // Explicit user_id filtering here is intentional defense-in-depth alongside RLS (api-specification.md's Authorization section).
    Optional<StatementTransactionJpaEntity> findByIdAndUserId(UUID id, UUID userId);

    List<StatementTransactionJpaEntity> findByStatementIdAndUserId(UUID statementId, UUID userId);

    @org.springframework.data.jpa.repository.Query("""
            select r from StatementTransactionJpaEntity r
            where r.userId = :userId
              and r.duplicateStatus = com.finance.domain.statement.DuplicateStatus.DUPLICATE
              and r.duplicateReason = com.finance.domain.statement.DuplicateReason.EXACT_REFERENCE
              and r.duplicateOverriddenAt is null
              and r.canonicalTransactionId is null
              and r.reviewStatus <> com.finance.domain.statement.ReviewStatus.REJECTED
              and r.duplicateOfTransactionId is not null
            """)
    List<StatementTransactionJpaEntity> findSkippedExactDuplicates(@org.springframework.data.repository.query.Param("userId") UUID userId);
}
