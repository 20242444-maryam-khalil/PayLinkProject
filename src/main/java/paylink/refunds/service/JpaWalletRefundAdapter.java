package paylink.refunds.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.Objects;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import paylink.ledger.entity.LedgerEntryEntity;
import paylink.ledger.entity.TransactionEntity;
import paylink.ledger.repository.LedgerEntryRepository;
import paylink.ledger.repository.TransactionRepository;
import paylink.refunds.service.RefundService.WalletRefundPort;
import paylink.wallet.entity.WalletEntity;
import paylink.wallet.repository.WalletRepository;

/**
 * Credits an approved refund to the customer's wallet and appends the REFUND transaction plus a
 * CREDIT ledger entry (FR-27).
 *
 * <p>Phase 2 gap: the previous version received the payment's wallet UUID and tried to parse it as
 * a numeric wallet id or use it as a wallet code, which could never resolve a wallet row. The port
 * now receives the walletCode stored on the payment, and the wallet is looked up (and locked) by
 * that code — the same key the wallet services use.
 */
@Component
public class JpaWalletRefundAdapter implements WalletRefundPort {

  private final WalletRepository walletRepository;
  private final TransactionRepository transactionRepository;
  private final LedgerEntryRepository ledgerEntryRepository;

  public JpaWalletRefundAdapter(
      WalletRepository walletRepository,
      TransactionRepository transactionRepository,
      LedgerEntryRepository ledgerEntryRepository) {
    this.walletRepository = Objects.requireNonNull(walletRepository, "walletRepository");
    this.transactionRepository =
        Objects.requireNonNull(transactionRepository, "transactionRepository");
    this.ledgerEntryRepository =
        Objects.requireNonNull(ledgerEntryRepository, "ledgerEntryRepository");
  }

  @Override
  @Transactional
  public void creditRefund(
      String walletCode,
      BigDecimal amount,
      String currency,
      String paymentRef,
      String description) {
    Objects.requireNonNull(walletCode, "walletCode must not be null");
    if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("Refund amount must be greater than zero");
    }

    WalletEntity wallet =
        walletRepository
            .findByWalletCodeForUpdate(walletCode)
            .orElseThrow(() -> new IllegalArgumentException("Wallet not found: " + walletCode));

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
}
