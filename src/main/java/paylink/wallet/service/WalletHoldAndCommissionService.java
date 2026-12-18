package paylink.wallet.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import paylink.ledger.entity.LedgerEntryEntity;
import paylink.ledger.entity.TransactionEntity;
import paylink.ledger.repository.LedgerEntryRepository;
import paylink.ledger.repository.TransactionRepository;
import paylink.wallet.entity.WalletEntity;
import paylink.wallet.repository.WalletRepository;

@Service
public class WalletHoldAndCommissionService {

  private static final BigDecimal AGENT_COMMISSION_RATE = new BigDecimal("0.4000");

  private final WalletRepository walletRepository;
  private final TransactionRepository transactionRepository;
  private final LedgerEntryRepository ledgerEntryRepository;

  public WalletHoldAndCommissionService(
      WalletRepository walletRepository,
      TransactionRepository transactionRepository,
      LedgerEntryRepository ledgerEntryRepository) {
    this.walletRepository = walletRepository;
    this.transactionRepository = transactionRepository;
    this.ledgerEntryRepository = ledgerEntryRepository;
  }

  @Transactional
  public WalletOperationResult holdFunds(
      String walletCode, BigDecimal amount, String transactionRef) {
    BigDecimal scaledAmount = requirePositiveAmount(amount);
    WalletEntity wallet = lockActiveWallet(walletCode);

    if (wallet.getAvailableBalance().compareTo(scaledAmount) < 0) {
      throw new IllegalStateException(
          "Insufficient available balance for hold on wallet: " + walletCode);
    }

    BigDecimal newAvailable = wallet.getAvailableBalance().subtract(scaledAmount);
    BigDecimal newPending = wallet.getPendingBalance().add(scaledAmount);
    wallet.setAvailableBalance(newAvailable);
    wallet.setPendingBalance(newPending);
    walletRepository.save(wallet);

    TransactionEntity tx =
        createTransaction(
            transactionRef,
            "BILL_PAYMENT",
            "PENDING",
            wallet.getCurrency(),
            scaledAmount,
            BigDecimal.ZERO,
            "Wallet hold on " + walletCode,
            null);
    appendLedgerEntry(tx, wallet, "DEBIT", scaledAmount, newAvailable);

    return toResult(wallet, tx, newAvailable);
  }

  @Transactional
  public WalletOperationResult captureHoldWithAgentCommission(
      String walletCode,
      String agentWalletCode,
      BigDecimal holdAmount,
      BigDecimal feeAmount,
      String transactionRef) {
    return captureHoldWithAgentCommission(
        walletCode, agentWalletCode, null, holdAmount, feeAmount, transactionRef);
  }

  @Transactional
  public WalletOperationResult captureHoldWithAgentCommission(
      String walletCode,
      String agentWalletCode,
      Long agentId,
      BigDecimal holdAmount,
      BigDecimal feeAmount,
      String transactionRef) {
    BigDecimal scaledHold = requirePositiveAmount(holdAmount);
    BigDecimal scaledFee =
        feeAmount != null
            ? feeAmount.setScale(4, RoundingMode.HALF_UP)
            : BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);

    WalletEntity wallet = lockActiveWallet(walletCode);
    if (wallet.getPendingBalance().compareTo(scaledHold) < 0) {
      throw new IllegalStateException(
          "Insufficient pending balance to capture on wallet: " + walletCode);
    }

    BigDecimal newPending = wallet.getPendingBalance().subtract(scaledHold);
    wallet.setPendingBalance(newPending);
    walletRepository.save(wallet);

    String txDescription =
        agentId != null
            ? "Captured hold on " + walletCode + " (agentId=" + agentId + ")"
            : "Captured hold on " + walletCode;

    TransactionEntity tx =
        createTransaction(
            transactionRef,
            "BILL_PAYMENT",
            "POSTED",
            wallet.getCurrency(),
            scaledHold,
            scaledFee,
            txDescription,
            OffsetDateTime.now());

    if (agentWalletCode != null
        && !agentWalletCode.isBlank()
        && scaledFee.compareTo(BigDecimal.ZERO) > 0) {
      BigDecimal commission =
          scaledFee.multiply(AGENT_COMMISSION_RATE).setScale(4, RoundingMode.HALF_UP);
      WalletEntity agentWallet = lockActiveWallet(agentWalletCode);
      BigDecimal newAgentAvailable = agentWallet.getAvailableBalance().add(commission);
      agentWallet.setAvailableBalance(newAgentAvailable);
      walletRepository.save(agentWallet);
      appendLedgerEntry(tx, agentWallet, "CREDIT", commission, newAgentAvailable);
    }

    return toResult(wallet, tx, wallet.getAvailableBalance());
  }

  @Transactional
  public WalletOperationResult releaseHold(
      String walletCode, BigDecimal amount, String transactionRef) {
    BigDecimal scaledAmount = requirePositiveAmount(amount);
    WalletEntity wallet = lockActiveWallet(walletCode);

    if (wallet.getPendingBalance().compareTo(scaledAmount) < 0) {
      throw new IllegalStateException(
          "Insufficient pending balance to release on wallet: " + walletCode);
    }

    BigDecimal newAvailable = wallet.getAvailableBalance().add(scaledAmount);
    BigDecimal newPending = wallet.getPendingBalance().subtract(scaledAmount);
    wallet.setAvailableBalance(newAvailable);
    wallet.setPendingBalance(newPending);
    walletRepository.save(wallet);

    TransactionEntity tx =
        createTransaction(
            transactionRef,
            "REFUND",
            "POSTED",
            wallet.getCurrency(),
            scaledAmount,
            BigDecimal.ZERO,
            "Released hold on " + walletCode,
            OffsetDateTime.now());
    appendLedgerEntry(tx, wallet, "CREDIT", scaledAmount, newAvailable);

    return toResult(wallet, tx, newAvailable);
  }

  private BigDecimal requirePositiveAmount(BigDecimal amount) {
    if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("Amount must be greater than zero");
    }
    return amount.setScale(4, RoundingMode.HALF_UP);
  }

  private WalletEntity lockActiveWallet(String walletCode) {
    WalletEntity wallet =
        walletRepository
            .findByWalletCodeForUpdate(walletCode)
            .orElseThrow(() -> new IllegalArgumentException("Wallet not found: " + walletCode));
    if (!"ACTIVE".equals(wallet.getStatus())) {
      throw new IllegalStateException("Wallet is not ACTIVE: " + walletCode);
    }
    return wallet;
  }

  private TransactionEntity createTransaction(
      String ref,
      String txType,
      String status,
      String currency,
      BigDecimal amount,
      BigDecimal feeAmount,
      String description,
      OffsetDateTime completedAt) {
    TransactionEntity tx = new TransactionEntity();
    tx.setTransactionRef(ref);
    tx.setTxType(txType);
    tx.setStatus(status);
    tx.setCurrency(currency);
    tx.setAmount(amount);
    tx.setFeeAmount(feeAmount.setScale(4, RoundingMode.HALF_UP));
    tx.setDescription(description);
    tx.setCompletedAt(completedAt);
    return transactionRepository.save(tx);
  }

  private void appendLedgerEntry(
      TransactionEntity tx,
      WalletEntity wallet,
      String entryType,
      BigDecimal amount,
      BigDecimal balanceAfter) {
    LedgerEntryEntity entry = new LedgerEntryEntity();
    entry.setTransaction(tx);
    entry.setWallet(wallet);
    entry.setEntryType(entryType);
    entry.setAmount(amount);
    entry.setBalanceAfter(balanceAfter);
    entry.setCurrency(wallet.getCurrency());
    ledgerEntryRepository.save(entry);
  }

  private WalletOperationResult toResult(
      WalletEntity wallet, TransactionEntity tx, BigDecimal balanceAfter) {
    return new WalletOperationResult(
        wallet.getWalletCode(),
        tx.getTransactionRef(),
        wallet.getAvailableBalance(),
        wallet.getPendingBalance(),
        balanceAfter);
  }
}
