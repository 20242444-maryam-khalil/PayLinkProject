package paylink.fraud;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import paylink.fraud.FraudRequestBuilder.FraudAccountSnapshot;
import paylink.fraud.FraudRequestBuilder.FraudAccountSnapshotPort;
import paylink.fraud.entity.FraudAccountSnapshotEntity;
import paylink.fraud.repository.FraudAccountSnapshotRepository;

/**
 * JPA implementation of {@link FraudAccountSnapshotPort}.
 *
 * <p>Phase 2 gap: the previous implementation kept the snapshot in an in-memory map although it was
 * already called "Jpa..." — every restart lost the 10-minute velocity block (FR-19) and every
 * account was reported as BASIC tier, so the verified daily limit of 30,000 EGP (FR-18) could never
 * apply. This implementation persists the fraud state in fraud_account_snapshots (V6).
 */
@Component
public class JpaFraudAccountSnapshotAdapter implements FraudAccountSnapshotPort {

  private final FraudAccountSnapshotRepository repository;

  public JpaFraudAccountSnapshotAdapter(FraudAccountSnapshotRepository repository) {
    this.repository = Objects.requireNonNull(repository, "repository must not be null");
  }

  @Override
  @Transactional(readOnly = true)
  public FraudAccountSnapshot loadAccountSnapshot(UUID accountId) {
    Objects.requireNonNull(accountId, "accountId must not be null");
    return repository
        .findById(accountId)
        .map(
            entity ->
                new FraudAccountSnapshot(
                    entity.getVerificationTier(),
                    entity.isPermanentlyBlocked(),
                    entity.getBlockedUntil()))
        .orElseGet(() -> new FraudAccountSnapshot(AccountVerificationTier.BASIC, false, null));
  }

  @Override
  @Transactional
  public void persistBlockedUntil(UUID accountId, Instant blockedUntil) {
    Objects.requireNonNull(accountId, "accountId must not be null");
    FraudAccountSnapshotEntity entity =
        repository
            .findById(accountId)
            .orElseGet(() -> new FraudAccountSnapshotEntity(accountId, null));
    entity.setBlockedUntil(blockedUntil);
    entity.setUpdatedAt(Instant.now());
    repository.save(entity);
  }
}
