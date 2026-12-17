package paylink.payments.state;

import paylink.payments.entity.PaymentEntity;
import paylink.payments.entity.PaymentStateHistoryEntity;

import java.time.Instant;

@FunctionalInterface
public interface PaymentStateHistoryAppender {
    PaymentStateHistoryEntity append(PaymentEntity payment,
                                     PaymentStatus fromState,
                                     PaymentStatus toState,
                                     String reason,
                                     Instant transitionedAt);
}