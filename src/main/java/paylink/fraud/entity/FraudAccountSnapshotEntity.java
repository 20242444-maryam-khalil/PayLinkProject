package paylink.fraud.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import paylink.fraud.AccountVerificationTier;

/**
 * Durable fraud state per account reference: verification tier, permanent block flag and the
 * temporary velocity block expiry (FR-19: more than 5 payments in 60 seconds blocks the account for
 * 10 minutes).
 *
 * <p>Replaces the previous in-memory map, which lost every block on restart and was not shared
 * between instances. Keyed by the account reference (UUID) that the payments domain uses.
 */
@Entity
@Table(name = "fraud_account_snapshots")
public class FraudAccountSnapshotEntity {

  @Id
  @Column(name = "account_ref", nullable = false)
  private UUID accountRef;

  @Enumerated(EnumType.STRING)
  @Column(name = "verification_tier", nullable = false, length = 16)
  private AccountVerificationTier verificationTier = AccountVerificationTier.BASIC;

  @Column(name = "permanently_blocked", nullable = false)
  private boolean permanentlyBlocked;

  @Column(name = "blocked_until")
  private Instant blockedUntil;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt = Instant.now();

  protected FraudAccountSnapshotEntity() {}

  public FraudAccountSnapshotEntity(UUID accountRef, AccountVerificationTier verificationTier) {
    this.accountRef = accountRef;
    this.verificationTier =
        verificationTier != null ? verificationTier : AccountVerificationTier.BASIC;
  }

  public UUID getAccountRef() {
    return accountRef;
  }

  public AccountVerificationTier getVerificationTier() {
    return verificationTier;
  }

  public void setVerificationTier(AccountVerificationTier verificationTier) {
    this.verificationTier = verificationTier;
  }

  public boolean isPermanentlyBlocked() {
    return permanentlyBlocked;
  }

  public void setPermanentlyBlocked(boolean permanentlyBlocked) {
    this.permanentlyBlocked = permanentlyBlocked;
  }

  public Instant getBlockedUntil() {
    return blockedUntil;
  }

  public void setBlockedUntil(Instant blockedUntil) {
    this.blockedUntil = blockedUntil;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  public void setUpdatedAt(Instant updatedAt) {
    this.updatedAt = updatedAt;
  }
}
