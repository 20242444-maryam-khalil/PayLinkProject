package paylink.payments;

import paylink.payments.entity.PaymentEntity;

import java.util.Optional;

public interface PaymentLookupPort {
    Optional<PaymentEntity> findByPaymentRef(String paymentRef);
}