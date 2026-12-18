package paylink.payments;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Component;
import paylink.payments.entity.PaymentEntity;

@Component
public class JpaPaymentLookupAdapter implements PaymentLookupPort {

  private final EntityManager entityManager;

  public JpaPaymentLookupAdapter(EntityManager entityManager) {
    this.entityManager = Objects.requireNonNull(entityManager, "entityManager must not be null");
  }

  @Override
  public Optional<PaymentEntity> findByPaymentRef(String paymentRef) {
    Objects.requireNonNull(paymentRef, "paymentRef must not be null");
    return entityManager
        .createQuery(
            "SELECT p FROM PaymentEntity p WHERE p.paymentRef = :paymentRef", PaymentEntity.class)
        .setParameter("paymentRef", paymentRef)
        .getResultStream()
        .findFirst();
  }

  @Override
  public Optional<PaymentEntity> loadPaymentWithLock(String paymentRef) {
    Objects.requireNonNull(paymentRef, "paymentRef must not be null");
    return entityManager
        .createQuery(
            "SELECT p FROM PaymentEntity p WHERE p.paymentRef = :paymentRef", PaymentEntity.class)
        .setParameter("paymentRef", paymentRef)
        .setLockMode(LockModeType.PESSIMISTIC_WRITE)
        .getResultStream()
        .findFirst();
  }
}
