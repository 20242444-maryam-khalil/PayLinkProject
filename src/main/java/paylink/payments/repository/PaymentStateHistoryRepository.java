package paylink.payments.repository;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import paylink.payments.entity.PaymentStateHistoryEntity;

public interface PaymentStateHistoryRepository
    extends JpaRepository<PaymentStateHistoryEntity, UUID> {
  List<PaymentStateHistoryEntity> findByPaymentRefOrderByTransitionedAtAsc(String paymentRef);
}
