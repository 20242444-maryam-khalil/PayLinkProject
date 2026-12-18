package paylink.payments.state;

import java.time.Instant;
import paylink.payments.entity.PaymentEntity;
import paylink.payments.entity.PaymentStateHistoryEntity;

@FunctionalInterface
public interface PaymentStateHistoryAppender {
  PaymentStateHistoryEntity append(
      PaymentEntity payment,
      PaymentStatus fromState,
      PaymentStatus toState,
      String reason,
      Instant transitionedAt);
}
