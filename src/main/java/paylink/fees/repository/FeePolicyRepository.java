package paylink.fees.repository;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import paylink.fees.entity.FeePolicyEntity;

public interface FeePolicyRepository extends JpaRepository<FeePolicyEntity, Long> {
    Optional<FeePolicyEntity> findByPolicyCodeAndActiveTrue(String policyCode);
}