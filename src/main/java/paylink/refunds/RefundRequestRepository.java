package paylink.refunds;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface RefundRequestRepository extends JpaRepository<RefundRequestEntity, UUID> {
    boolean existsByPaymentRefAndStatus(String paymentRef, RefundStatus status);
    List<RefundRequestEntity> findByPaymentRefOrderByCreatedAtDesc(String paymentRef);
}