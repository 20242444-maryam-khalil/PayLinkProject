package paylink.payments.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import paylink.payments.entity.PaymentStateHistoryEntity;

import java.util.List;
import java.util.UUID;

public interface PaymentStateHistoryRepository extends JpaRepository<PaymentStateHistoryEntity, UUID> {
    List<PaymentStateHistoryEntity> findByPaymentRefOrderByTransitionedAtAsc(String paymentRef);
}