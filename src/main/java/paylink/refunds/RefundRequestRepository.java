package paylink.refunds;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RefundRequestRepository extends JpaRepository<RefundRequestEntity, UUID> {
  boolean existsByPaymentRefAndStatus(String paymentRef, RefundStatus status);

  List<RefundRequestEntity> findByPaymentRefOrderByCreatedAtDesc(String paymentRef);
}
