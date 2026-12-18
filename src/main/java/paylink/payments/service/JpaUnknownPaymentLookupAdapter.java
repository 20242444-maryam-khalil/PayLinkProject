package paylink.payments.service;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Component;
import paylink.payments.entity.PaymentEntity;
import paylink.payments.repository.PaymentRepository;
import paylink.payments.service.UnknownPaymentReconciliationJob.UnknownPaymentLookupPort;
import paylink.payments.state.PaymentStatus;

/**
 * JPA implementation of {@link UnknownPaymentLookupPort}.
 *
 * <p>Phase 2 gap: the scheduled Unknown re-query job had no implementation of this port, so the
 * Spring context could not start and the 1m/5m/15m re-query (FR-13, hard case 2) never ran. This
 * adapter queries the persisted payments.
 */
@Component
public class JpaUnknownPaymentLookupAdapter implements UnknownPaymentLookupPort {

  private final PaymentRepository paymentRepository;

  public JpaUnknownPaymentLookupAdapter(PaymentRepository paymentRepository) {
    this.paymentRepository = Objects.requireNonNull(paymentRepository, "paymentRepository");
  }

  @Override
  public List<PaymentEntity> findUnknownPaymentsDueBefore(PaymentStatus status, Instant cutoff) {
    return paymentRepository.findDuePayments(status, cutoff);
  }
}
