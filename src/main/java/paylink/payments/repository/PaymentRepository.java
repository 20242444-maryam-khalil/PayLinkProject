package paylink.payments.repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import paylink.payments.entity.PaymentEntity;
import paylink.payments.state.PaymentStatus;

/**
 * Persistence for {@link PaymentEntity}.
 *
 * <p>V4 shipped the payments table but no repository, so payments were never written by the payment
 * flow. This repository closes that gap: {@code processPayment} now saves the payment row, and the
 * fraud / support-search / reconciliation paths read from it.
 */
public interface PaymentRepository extends JpaRepository<PaymentEntity, UUID> {

  Optional<PaymentEntity> findByPaymentRef(String paymentRef);

  /**
   * Sum of total amounts (bill + fee) for the account's payments that still moved or still hold
   * money today. Used by the daily tier limit fraud check (FR-18): COMPLETED payments plus
   * in-flight holds (FUNDS_HELD / SENT_TO_BILLER / UNKNOWN) so parallel payments cannot bypass the
   * daily cap.
   */
  @Query(
      """
            SELECT COALESCE(SUM(p.totalAmount), 0)
            FROM PaymentEntity p
            WHERE p.accountId = :accountId
              AND p.status IN :statuses
              AND p.createdAt >= :since
            """)
  BigDecimal sumTotalAmountByAccountIdAndStatusesSince(
      @Param("accountId") UUID accountId,
      @Param("statuses") Collection<PaymentStatus> statuses,
      @Param("since") Instant since);

  /** Payment timestamps used by the velocity check (FR-19): >5 payments in 60s blocks 10m. */
  List<PaymentEntity> findByAccountIdAndCreatedAtAfter(UUID accountId, Instant since);

  /**
   * Payments in the given status whose next re-query is due (a NULL next_retry_at counts as due,
   * e.g. rows written before the retry schedule was introduced).
   */
  @Query(
      """
            SELECT p
            FROM PaymentEntity p
            WHERE p.status = :status
              AND (p.nextRetryAt IS NULL OR p.nextRetryAt <= :cutoff)
            ORDER BY p.createdAt ASC
            """)
  List<PaymentEntity> findDuePayments(
      @Param("status") PaymentStatus status, @Param("cutoff") Instant cutoff);
}
