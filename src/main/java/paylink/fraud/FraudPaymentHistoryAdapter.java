package paylink.fraud;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import paylink.fraud.FraudRequestBuilder.FraudPaymentHistoryPort;
import paylink.payments.entity.PaymentEntity;
import paylink.payments.repository.PaymentRepository;
import paylink.payments.state.PaymentStatus;

/**
 * Reads the fraud history (FR-18 daily tier limit, FR-19 velocity) from the persisted payments.
 *
 * <p>Phase 2 gap: the previous implementation always returned zero spend and an empty payment list,
 * so the daily tier limit and the velocity block could never trigger at runtime. With payments now
 * persisted (see PaymentRepository), the chain evaluates real history.
 */
@Component
@Transactional(readOnly = true)
public class FraudPaymentHistoryAdapter implements FraudPaymentHistoryPort {

  /**
   * Statuses whose money still counts against the daily limit: in-flight holds still reserve the
   * money, and completed payments spent it. FAILED/REJECTED/REFUNDED payments released the money
   * back, so they do not count.
   */
  private static final List<PaymentStatus> COUNTED_STATUSES =
      List.of(
          PaymentStatus.FUNDS_HELD,
          PaymentStatus.SENT_TO_BILLER,
          PaymentStatus.UNKNOWN,
          PaymentStatus.COMPLETED);

  private final PaymentRepository paymentRepository;

  public FraudPaymentHistoryAdapter(PaymentRepository paymentRepository) {
    this.paymentRepository = Objects.requireNonNull(paymentRepository, "paymentRepository");
  }

  @Override
  public BigDecimal sumCompletedOrHeldAmountSince(UUID accountId, UUID walletId, Instant since) {
    Objects.requireNonNull(accountId, "accountId must not be null");
    Objects.requireNonNull(since, "since must not be null");
    BigDecimal sum =
        paymentRepository.sumTotalAmountByAccountIdAndStatusesSince(
            accountId, COUNTED_STATUSES, since);
    return sum != null ? sum : BigDecimal.ZERO;
  }

  @Override
  public List<Instant> findPaymentTimestampsSince(UUID accountId, UUID walletId, Instant since) {
    Objects.requireNonNull(accountId, "accountId must not be null");
    Objects.requireNonNull(since, "since must not be null");
    return paymentRepository.findByAccountIdAndCreatedAtAfter(accountId, since).stream()
        .map(PaymentEntity::getCreatedAt)
        .filter(Objects::nonNull)
        .toList();
  }
}
