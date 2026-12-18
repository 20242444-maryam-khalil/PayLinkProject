package paylink.payments.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import paylink.ledger.entity.LedgerEntryEntity;
import paylink.ledger.entity.TransactionEntity;
import paylink.ledger.repository.LedgerEntryRepository;
import paylink.ledger.repository.TransactionRepository;
import paylink.payments.PaymentLookupPort;
import paylink.payments.entity.PaymentEntity;
import paylink.payments.event.PaymentCompletedEvent;
import paylink.payments.event.PaymentFailedEvent;
import paylink.payments.state.PaymentStateRegistry;
import paylink.payments.state.PaymentStatus;
import paylink.refunds.dto.SupportCustomerSummaryDto;
import paylink.refunds.service.JpaWalletRefundAdapter;
import paylink.wallet.entity.WalletEntity;
import paylink.wallet.repository.WalletRepository;

/**
 * Unit tests for the two JPA adapters Member 2 added in the Phase 2 fixes: the support-search
 * enrichment adapter (FR-20) and the wallet refund adapter (FR-27).
 */
@ExtendWith(MockitoExtension.class)
class PaymentAdaptersTest {

  // ------------------------------------------------------------------ enrichment

  @Mock private WalletRepository walletRepository;
  @Mock private TransactionRepository transactionRepository;
  @Mock private LedgerEntryRepository ledgerEntryRepository;
  @Mock private paylink.payments.repository.PaymentRepository paymentRepository;

  // ------------------------------------------------------------------ refund

  @Mock private PaymentLookupPort paymentLookupPort;
  @Mock private paylink.wallet.service.WalletHoldAndCommissionService walletHoldService;
  @Mock private ApplicationEventPublisher eventPublisher;

  private JpaSupportSearchEnrichmentAdapter enrichmentAdapter;

  @BeforeEach
  void setUp() {
    enrichmentAdapter =
        new JpaSupportSearchEnrichmentAdapter(
            walletRepository, transactionRepository, ledgerEntryRepository, paymentRepository);
  }

  private PaymentEntity payment() {
    PaymentEntity payment =
        new PaymentEntity(
            "PAY-A1",
            "idem-a1",
            UUID.randomUUID(),
            "ELECTRO_CO",
            "METER-1",
            new BigDecimal("350.00"),
            new BigDecimal("2.50"),
            new BigDecimal("352.50"),
            "EGP");
    payment.setWalletCode("WALLET-A1");
    payment.setStatus(PaymentStatus.COMPLETED);
    payment.setRetryCount(1);
    return payment;
  }

  @Test
  @DisplayName("Enrichment: customer summary is resolved through wallet -> account -> user")
  void customerResolvedThroughWalletAndAccount() {
    paylink.accounts.entity.UserEntity user = new paylink.accounts.entity.UserEntity();
    user.setExternalRef("ext-1");
    user.setFullName("Sara Mahmoud");
    user.setEmail("sara@example.com");

    paylink.accounts.entity.AccountEntity account = new paylink.accounts.entity.AccountEntity();
    account.setUser(user);
    account.setAccountNumber("ACC-1");
    account.setAccountType("CONSUMER");
    account.setStatus("ACTIVE");

    WalletEntity wallet = new WalletEntity();
    wallet.setAccount(account);
    wallet.setWalletCode("WALLET-A1");

    when(walletRepository.findByWalletCode("WALLET-A1")).thenReturn(Optional.of(wallet));

    Optional<SupportCustomerSummaryDto> customer =
        enrichmentAdapter.findCustomerByPayment(payment());

    assertTrue(customer.isPresent());
    assertEquals("Sara Mahmoud", customer.get().fullName());
    assertEquals("ACC-1", customer.get().accountNumber());
  }

  @Test
  @DisplayName("Enrichment: payment without a wallet code yields no customer summary")
  void missingWalletCodeYieldsNoCustomer() {
    PaymentEntity payment = payment();
    payment.setWalletCode(null);
    assertTrue(enrichmentAdapter.findCustomerByPayment(payment).isEmpty());
  }

  @Test
  @DisplayName("Enrichment: ledger entries join the -H/-C/-R wallet transactions of a payment")
  void ledgerEntriesJoinPaymentTransactions() {
    TransactionEntity hold = new TransactionEntity();
    hold.setTransactionRef("PAY-A1-H");
    hold.setTxType("BILL_PAYMENT");
    hold.setStatus("PENDING");
    hold.setFeeAmount(BigDecimal.ZERO);
    hold.setDescription("hold");

    TransactionEntity capture = new TransactionEntity();
    capture.setTransactionRef("PAY-A1-C");
    capture.setTxType("BILL_PAYMENT");
    capture.setStatus("POSTED");
    capture.setFeeAmount(new BigDecimal("2.50"));
    capture.setDescription("capture");

    when(transactionRepository.findByTransactionRefIn(any())).thenReturn(List.of(hold, capture));
    when(ledgerEntryRepository.findByTransactionIdOrderByCreatedAtAsc(any()))
        .thenAnswer(
            inv -> {
              LedgerEntryEntity entry = new LedgerEntryEntity();
              WalletEntity wallet = new WalletEntity();
              wallet.setWalletCode("WALLET-A1");
              entry.setWallet(wallet);
              entry.setEntryType("DEBIT");
              entry.setAmount(new BigDecimal("352.50"));
              entry.setBalanceAfter(new BigDecimal("647.50"));
              entry.setCurrency("EGP");
              return List.of(entry);
            });

    var entries = enrichmentAdapter.findLedgerEntriesByPaymentRef("PAY-A1");

    assertEquals(2, entries.size());
    assertEquals("PAY-A1-H", entries.get(0).transactionRef());
    assertEquals("WALLET-A1", entries.get(0).walletCode());
  }

  @Test
  @DisplayName("Enrichment: retry attempts are rebuilt from the 1m/5m/15m schedule")
  void retryAttemptsRebuiltFromSchedule() {
    PaymentEntity payment = payment();
    when(paymentRepository.findByPaymentRef("PAY-A1")).thenReturn(Optional.of(payment));

    var attempts = enrichmentAdapter.findRetryAttemptsByPaymentRef("PAY-A1");

    assertEquals(3, attempts.size());
    assertEquals("EXECUTED", attempts.get(0).status());
    assertEquals("SCHEDULED", attempts.get(2).status());
    assertEquals(
        Duration.ofMinutes(1),
        Duration.between(payment.getCreatedAt(), attempts.get(0).scheduledAt()));
  }

  @Test
  @DisplayName(
      "Refund adapter: credits the wallet and writes the REFUND transaction + ledger entry")
  void refundCreditsWalletAndLedger() {
    WalletEntity wallet = new WalletEntity();
    wallet.setWalletCode("WALLET-R1");
    wallet.setCurrency("EGP");
    wallet.setAvailableBalance(new BigDecimal("100.00"));
    when(walletRepository.findByWalletCodeForUpdate("WALLET-R1")).thenReturn(Optional.of(wallet));

    JpaWalletRefundAdapter refundAdapter =
        new JpaWalletRefundAdapter(walletRepository, transactionRepository, ledgerEntryRepository);
    refundAdapter.creditRefund(
        "WALLET-R1", new BigDecimal("352.50"), "EGP", "PAY-R1", "refund approved");

    assertEquals(0, new BigDecimal("452.50").compareTo(wallet.getAvailableBalance()));
    ArgumentCaptor<TransactionEntity> txCaptor = ArgumentCaptor.forClass(TransactionEntity.class);
    verify(transactionRepository).save(txCaptor.capture());
    assertEquals("PAY-R1", txCaptor.getValue().getTransactionRef());
    assertEquals("REFUND", txCaptor.getValue().getTxType());

    ArgumentCaptor<LedgerEntryEntity> entryCaptor =
        ArgumentCaptor.forClass(LedgerEntryEntity.class);
    verify(ledgerEntryRepository).save(entryCaptor.capture());
    assertEquals("CREDIT", entryCaptor.getValue().getEntryType());
  }

  @Test
  @DisplayName("Refund adapter: an unknown wallet code is rejected")
  void refundRejectsUnknownWallet() {
    when(walletRepository.findByWalletCodeForUpdate("WALLET-NOPE")).thenReturn(Optional.empty());
    JpaWalletRefundAdapter refundAdapter =
        new JpaWalletRefundAdapter(walletRepository, transactionRepository, ledgerEntryRepository);

    assertThrows(
        IllegalArgumentException.class,
        () ->
            refundAdapter.creditRefund(
                "WALLET-NOPE", new BigDecimal("10.00"), "EGP", "PAY-R1", "refund"));
  }

  @Test
  @DisplayName("Settlement service: confirmed outcome captures the hold, completes and publishes")
  void settlementConfirmedCapturesAndCompletes() {
    PaymentSettlementService settlementService =
        new PaymentSettlementService(
            paymentLookupPort,
            new PaymentStateRegistry(),
            (p, f, t, r, at) -> null,
            walletHoldService,
            eventPublisher);
    PaymentEntity payment = payment();
    payment.setStatus(PaymentStatus.UNKNOWN);
    when(paymentLookupPort.loadPaymentWithLock("PAY-A1")).thenReturn(Optional.of(payment));
    when(walletHoldService.captureHoldWithAgentCommission(
            anyString(), any(), any(), any(), any(), anyString()))
        .thenReturn(
            new paylink.wallet.service.WalletOperationResult(
                "WALLET-A1", "TX-C", BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));

    settlementService.settlePaymentOutcome(
        "PAY-A1",
        "WALLET-A1",
        null,
        null,
        new BigDecimal("352.50"),
        new BigDecimal("2.50"),
        "EGP",
        "idem-a1",
        "ELECTRO_CO",
        true,
        "confirmed on re-query");

    assertEquals(PaymentStatus.COMPLETED, payment.getStatus());
    verify(eventPublisher).publishEvent(any(PaymentCompletedEvent.class));
  }

  @Test
  @DisplayName("Settlement service: refused outcome releases the hold, fails and publishes")
  void settlementRefusedReleasesAndFails() {
    PaymentSettlementService settlementService =
        new PaymentSettlementService(
            paymentLookupPort,
            new PaymentStateRegistry(),
            (p, f, t, r, at) -> null,
            walletHoldService,
            eventPublisher);
    PaymentEntity payment = payment();
    payment.setStatus(PaymentStatus.UNKNOWN);
    when(paymentLookupPort.loadPaymentWithLock("PAY-A1")).thenReturn(Optional.of(payment));
    when(walletHoldService.releaseHold(anyString(), any(), anyString()))
        .thenReturn(
            new paylink.wallet.service.WalletOperationResult(
                "WALLET-A1", "TX-R", BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));

    settlementService.settlePaymentOutcome(
        "PAY-A1",
        "WALLET-A1",
        null,
        null,
        new BigDecimal("352.50"),
        new BigDecimal("2.50"),
        "EGP",
        "idem-a1",
        "ELECTRO_CO",
        false,
        "refused on re-query");

    // Brief 2.5: a refused payment goes Failed -> Refunded once the hold is released.
    assertEquals(PaymentStatus.REFUNDED, payment.getStatus());
    verify(eventPublisher).publishEvent(any(PaymentFailedEvent.class));
  }

  @Test
  @DisplayName("Settlement service: terminal payments are never settled twice")
  void settlementIgnoresTerminalPayments() {
    PaymentSettlementService settlementService =
        new PaymentSettlementService(
            paymentLookupPort,
            new PaymentStateRegistry(),
            (p, f, t, r, at) -> null,
            walletHoldService,
            eventPublisher);
    PaymentEntity payment = payment();
    payment.setStatus(PaymentStatus.COMPLETED);
    when(paymentLookupPort.loadPaymentWithLock("PAY-A1")).thenReturn(Optional.of(payment));

    settlementService.settlePaymentOutcome(
        "PAY-A1",
        "WALLET-A1",
        null,
        null,
        new BigDecimal("352.50"),
        new BigDecimal("2.50"),
        "EGP",
        "idem-a1",
        "ELECTRO_CO",
        true,
        "duplicate callback");

    assertEquals(PaymentStatus.COMPLETED, payment.getStatus());
    verify(walletHoldService, never())
        .captureHoldWithAgentCommission(anyString(), any(), any(), any(), any(), anyString());
    verify(eventPublisher, never()).publishEvent(any());
  }
}
