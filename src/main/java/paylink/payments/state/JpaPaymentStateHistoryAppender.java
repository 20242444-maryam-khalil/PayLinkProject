package paylink.payments.state;

import java.time.Instant;
import org.springframework.stereotype.Component;
import paylink.payments.entity.PaymentEntity;
import paylink.payments.entity.PaymentStateHistoryEntity;
import paylink.payments.repository.PaymentStateHistoryRepository;

@Component
public class JpaPaymentStateHistoryAppender implements PaymentStateHistoryAppender {

  private final PaymentStateHistoryRepository repository;

  public JpaPaymentStateHistoryAppender(PaymentStateHistoryRepository repository) {
    this.repository = repository;
  }

  @Override
  public PaymentStateHistoryEntity append(
      PaymentEntity payment,
      PaymentStatus fromState,
      PaymentStatus toState,
      String reason,
      Instant transitionedAt) {
    PaymentStateHistoryEntity entry =
        new PaymentStateHistoryEntity(
            payment.getId(), payment.getPaymentRef(), fromState, toState, reason, transitionedAt);
    return repository.save(entry);
  }
}
