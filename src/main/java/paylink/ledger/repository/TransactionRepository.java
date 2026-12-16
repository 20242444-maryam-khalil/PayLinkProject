package paylink.ledger.repository;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import paylink.ledger.entity.TransactionEntity;

public interface TransactionRepository extends JpaRepository<TransactionEntity, Long> {
    Optional<TransactionEntity> findByTransactionRef(String transactionRef);

    long countByCreatedAtBetween(OffsetDateTime startInclusive, OffsetDateTime endExclusive);

    @Query("""
            SELECT COALESCE(SUM(t.amount), 0)
            FROM TransactionEntity t
            WHERE t.status = 'POSTED'
              AND t.createdAt >= :startInclusive
              AND t.createdAt < :endExclusive
            """)
    BigDecimal sumPostedAmountBetween(
            @Param("startInclusive") OffsetDateTime startInclusive,
            @Param("endExclusive") OffsetDateTime endExclusive);

    @Query("""
            SELECT COALESCE(SUM(t.feeAmount), 0)
            FROM TransactionEntity t
            WHERE t.status = 'POSTED'
              AND t.createdAt >= :startInclusive
              AND t.createdAt < :endExclusive
            """)
    BigDecimal sumPostedFeesBetween(
            @Param("startInclusive") OffsetDateTime startInclusive,
            @Param("endExclusive") OffsetDateTime endExclusive);
}