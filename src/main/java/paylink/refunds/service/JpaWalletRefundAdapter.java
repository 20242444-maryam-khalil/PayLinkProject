package paylink.refunds.service;

import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import paylink.ledger.entity.LedgerEntryEntity;
import paylink.ledger.entity.TransactionEntity;
import paylink.ledger.repository.LedgerEntryRepository;
import paylink.ledger.repository.TransactionRepository;
import paylink.wallet.entity.WalletEntity;
import paylink.wallet.repository.WalletRepository;

@Component
public class JpaWalletRefundAdapter implements RefundService.WalletRefundPort {

  private final EntityManager entityManager;
  private final WalletRepository walletRepository;
  private final TransactionRepository transactionRepository;
  private final LedgerEntryRepository ledgerEntryRepository;

  public JpaWalletRefundAdapter(
      EntityManager entityManager,
      WalletRepository walletRepository,
      TransactionRepository transactionRepository,
      LedgerEntryRepository ledgerEntryRepository) {
    this.entityManager = Objects.requireNonNull(entityManager);
    this.walletRepository = Objects.requireNonNull(walletRepository);
    this.transactionRepository = Objects.requireNonNull(transactionRepository);
    this.ledgerEntryRepository = Objects.requireNonNull(ledgerEntryRepository);
  }

  @Override
  @Transactional
  public void creditRefund(
      UUID walletId, BigDecimal amount, String currency, String paymentRef, String description) {
    Objects.requireNonNull(walletId, "walletId must not be null");
    if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("Refund amount must be greater than zero");
    }

    WalletEntity wallet = resolveWallet(walletId);

    BigDecimal scaledAmount = amount.setScale(4, RoundingMode.HALF_UP);
    BigDecimal newAvailable = wallet.getAvailableBalance().add(scaledAmount);
    wallet.setAvailableBalance(newAvailable);
    walletRepository.save(wallet);

    TransactionEntity tx = new TransactionEntity();
    tx.setTransactionRef(paymentRef);
    tx.setTxType("REFUND");
    tx.setStatus("POSTED");
    tx.setCurrency(currency != null ? currency : wallet.getCurrency());
    tx.setAmount(scaledAmount);
    tx.setFeeAmount(BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP));
    tx.setDescription(description);
    tx.setCompletedAt(OffsetDateTime.now());
    TransactionEntity savedTx = transactionRepository.save(tx);

    LedgerEntryEntity entry = new LedgerEntryEntity();
    entry.setTransaction(savedTx);
    entry.setWallet(wallet);
    entry.setEntryType("CREDIT");
    entry.setAmount(scaledAmount);
    entry.setBalanceAfter(newAvailable);
    entry.setCurrency(tx.getCurrency());
    ledgerEntryRepository.save(entry);
  }

  private WalletEntity resolveWallet(UUID walletId) {
    String raw = walletId.toString();
    try {
      Long numericId = Long.parseLong(raw);
      WalletEntity byId = entityManager.find(WalletEntity.class, numericId);
      if (byId != null) {
        return byId;
      }
    } catch (NumberFormatException ignored) {
      // Fall back to walletCode lookup if stored as a string code
    }

    return entityManager
        .createQuery("SELECT w FROM WalletEntity w WHERE w.walletCode = :code", WalletEntity.class)
        .setParameter("code", raw)
        .getResultStream()
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Wallet not found: " + walletId));
  }
}
