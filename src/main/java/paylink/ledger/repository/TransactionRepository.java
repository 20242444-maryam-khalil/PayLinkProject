package paylink.ledger.repository;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import paylink.ledger.entity.TransactionEntity;

public interface TransactionRepository extends JpaRepository<TransactionEntity, Long> {
  Optional<TransactionEntity> findByTransactionRef(String transactionRef);

  /**
   * All wallet transactions belonging to one payment (ref, ref-H hold, ref-C capture, ref-R
   * release).
   */
  List<TransactionEntity> findByTransactionRefIn(Collection<String> transactionRefs);

  long countByCreatedAtBetween(OffsetDateTime startInclusive, OffsetDateTime endExclusive);

  @Query(
      """
            SELECT COALESCE(SUM(t.amount), 0)
            FROM TransactionEntity t
            WHERE t.status = 'POSTED'
              AND t.createdAt >= :startInclusive
              AND t.createdAt < :endExclusive
            """)
  BigDecimal sumPostedAmountBetween(
      @Param("startInclusive") OffsetDateTime startInclusive,
      @Param("endExclusive") OffsetDateTime endExclusive);

  @Query(
      """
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
