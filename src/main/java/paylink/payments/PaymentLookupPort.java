package paylink.payments;

import java.util.Optional;
import paylink.payments.entity.PaymentEntity;

public interface PaymentLookupPort {
  Optional<PaymentEntity> findByPaymentRef(String paymentRef);

  Optional<PaymentEntity> loadPaymentWithLock(String paymentRef);
}
