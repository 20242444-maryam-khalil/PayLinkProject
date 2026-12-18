package paylink.payments.service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import paylink.accounts.entity.AccountEntity;
import paylink.accounts.entity.UserEntity;
import paylink.ledger.entity.LedgerEntryEntity;
import paylink.ledger.entity.TransactionEntity;
import paylink.ledger.repository.LedgerEntryRepository;
import paylink.ledger.repository.TransactionRepository;
import paylink.payments.entity.PaymentEntity;
import paylink.payments.repository.PaymentRepository;
import paylink.payments.service.SupportSearchService.SupportSearchEnrichmentPort;
import paylink.refunds.dto.SupportBillerSummaryDto;
import paylink.refunds.dto.SupportCustomerSummaryDto;
import paylink.refunds.dto.SupportLedgerEntryDto;
import paylink.refunds.dto.SupportRetryAttemptDto;
import paylink.wallet.entity.WalletEntity;
import paylink.wallet.repository.WalletRepository;

/**
 * JPA implementation of {@link SupportSearchEnrichmentPort}.
 *
 * <p>Phase 2 gap: the support search service (FR-20) required this port but no implementation
 * existed, so the Spring context could not start. This adapter joins the persisted data:
 * wallet/account/user for the customer summary, and the wallet ledger transactions created for the
 * payment ref for the ledger entries.
 *
 * <p>The biller summary is left empty on purpose: there is no biller catalog yet (Member 3's
 * module), and {@code searchByPaymentRef} already falls back to a summary built from the payment
 * row itself.
 */
@Component
@Transactional(readOnly = true)
public class JpaSupportSearchEnrichmentAdapter implements SupportSearchEnrichmentPort {

  static final List<Duration> RETRY_DELAYS =
      List.of(Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(15));

  private static final Set<String> PAYMENT_TX_SUFFIXES = Set.of("", "-H", "-C", "-R");

  private final WalletRepository walletRepository;
  private final TransactionRepository transactionRepository;
  private final LedgerEntryRepository ledgerEntryRepository;
  private final PaymentRepository paymentRepository;

  public JpaSupportSearchEnrichmentAdapter(
      WalletRepository walletRepository,
      TransactionRepository transactionRepository,
      LedgerEntryRepository ledgerEntryRepository,
      PaymentRepository paymentRepository) {
    this.walletRepository = Objects.requireNonNull(walletRepository, "walletRepository");
    this.transactionRepository =
        Objects.requireNonNull(transactionRepository, "transactionRepository");
    this.ledgerEntryRepository =
        Objects.requireNonNull(ledgerEntryRepository, "ledgerEntryRepository");
    this.paymentRepository = Objects.requireNonNull(paymentRepository, "paymentRepository");
  }

  @Override
  public Optional<SupportCustomerSummaryDto> findCustomerByPayment(PaymentEntity payment) {
    Objects.requireNonNull(payment, "payment must not be null");
    if (payment.getWalletCode() == null || payment.getWalletCode().isBlank()) {
      return Optional.empty();
    }
    return walletRepository
        .findByWalletCode(payment.getWalletCode())
        .flatMap(wallet -> toCustomerSummary(wallet.getAccount()));
  }

  @Override
  public Optional<SupportBillerSummaryDto> findBillerByCode(
      String billerCode, String billerAccountRef) {
    // No biller catalog exists yet (Member 3's biller module). Returning empty lets
    // SupportSearchService fall back to the summary derived from the payment itself.
    return Optional.empty();
  }

  @Override
  public List<SupportLedgerEntryDto> findLedgerEntriesByPaymentRef(String paymentRef) {
    Objects.requireNonNull(paymentRef, "paymentRef must not be null");
    List<String> refs = PAYMENT_TX_SUFFIXES.stream().map(paymentRef::concat).toList();
    List<TransactionEntity> transactions = transactionRepository.findByTransactionRefIn(refs);

    List<SupportLedgerEntryDto> entries = new ArrayList<>();
    for (TransactionEntity tx : transactions) {
      for (LedgerEntryEntity entry :
          ledgerEntryRepository.findByTransactionIdOrderByCreatedAtAsc(tx.getId())) {
        WalletEntity wallet = entry.getWallet();
        entries.add(
            new SupportLedgerEntryDto(
                tx.getTransactionRef(),
                tx.getTxType(),
                tx.getStatus(),
                entry.getEntryType(),
                wallet != null ? wallet.getWalletCode() : null,
                entry.getAmount(),
                tx.getFeeAmount(),
                entry.getBalanceAfter(),
                entry.getCurrency(),
                tx.getDescription(),
                tx.getCreatedAt() != null ? tx.getCreatedAt().toInstant() : null));
      }
    }
    entries.sort(
        Comparator.comparing(
            SupportLedgerEntryDto::occurredAt, Comparator.nullsLast(Comparator.naturalOrder())));
    return entries;
  }

  @Override
  public List<SupportRetryAttemptDto> findRetryAttemptsByPaymentRef(String paymentRef) {
    return paymentRepository
        .findByPaymentRef(paymentRef)
        .map(this::buildRetryAttempts)
        .orElseGet(List::of);
  }

  /**
   * Rebuilds the 1m/5m/15m re-query schedule from the payment row: scheduled at = created + delay,
   * executed when the attempt index is below the stored retry count.
   */
  private List<SupportRetryAttemptDto> buildRetryAttempts(PaymentEntity payment) {
    Instant createdAt = payment.getCreatedAt() != null ? payment.getCreatedAt() : Instant.now();
    List<SupportRetryAttemptDto> attempts = new ArrayList<>();
    for (int i = 0; i < RETRY_DELAYS.size(); i++) {
      Instant scheduledAt = createdAt.plus(RETRY_DELAYS.get(i));
      boolean executed = i < payment.getRetryCount();
      attempts.add(
          new SupportRetryAttemptDto(
              i + 1,
              executed ? "EXECUTED" : "SCHEDULED",
              scheduledAt,
              executed ? scheduledAt : null,
              executed ? "BILLER_STATUS_QUERY" : "PENDING",
              "Automated re-query " + (i + 1) + " of " + RETRY_DELAYS.size()));
    }
    return attempts;
  }

  private Optional<SupportCustomerSummaryDto> toCustomerSummary(AccountEntity account) {
    if (account == null) {
      return Optional.empty();
    }
    UserEntity user = account.getUser();
    if (user == null) {
      return Optional.empty();
    }
    return Optional.of(
        new SupportCustomerSummaryDto(
            user.getId(),
            user.getExternalRef(),
            user.getFullName(),
            user.getEmail(),
            account.getId(),
            account.getAccountNumber(),
            account.getAccountType(),
            account.getStatus()));
  }
}
