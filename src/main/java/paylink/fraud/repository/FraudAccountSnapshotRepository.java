package paylink.fraud.repository;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import paylink.fraud.entity.FraudAccountSnapshotEntity;

public interface FraudAccountSnapshotRepository
    extends JpaRepository<FraudAccountSnapshotEntity, UUID> {}
