package paylink.payments;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import paylink.fraud.FraudCheckResult;
import paylink.fraud.FraudRequestBuilder;
import paylink.payments.entity.PaymentEntity;
import paylink.payments.entity.PaymentStateHistoryEntity;
import paylink.payments.event.PaymentFailedEvent;
import paylink.payments.event.PaymentProcessingEvent;
import paylink.payments.idempotency.IdempotencyService;
import paylink.payments.repository.PaymentRepository;
import paylink.payments.service.PaymentService;
import paylink.payments.service.PaymentService.BillerOutcome;
import paylink.payments.service.PaymentService.BillerPaymentResponse;
import paylink.payments.service.PaymentService.BillerPort;
import paylink.payments.service.PaymentService.ProcessPaymentCommand;
import paylink.payments.service.PaymentSettlementService;
import paylink.payments.service.UnknownPaymentReconciliationJob;
import paylink.payments.state.InvalidPaymentStateTransitionException;
import paylink.payments.state.PaymentContext;
import paylink.payments.state.PaymentStateRegistry;
import paylink.payments.state.PaymentStatus;
import paylink.wallet.service.WalletHoldAndCommissionService;
import paylink.wallet.service.WalletOperationResult;

/**
 * Hard case 2 (FR-13): ElectroCo answers slower than the 10s biller timeout. The payment becomes
 * UNKNOWN, the 352.50 EGP stays held, the customer is told the payment is being processed, and
 * PayLink re-queries the biller at 1, 5 and 15 minutes. An UNKNOWN payment is NEVER auto-refunded.
 *
 * <p>Phase 2 gap: the previous version of this file compared two constants (12 &gt; 10) against
 * test-local mock interfaces and never invoked the real orchestration. This version drives the REAL
 * PaymentService (with a BillerPort that simulates the slow biller by throwing TimeoutException,
 * which is exactly the port's timeout contract) and the REAL UnknownPaymentReconciliationJob for
 * the re-query schedule.
 */
@ExtendWith(MockitoExtension.class)
class HardCase2BillerTimeoutUnknownTest {

  private static final BigDecimal BILL = new BigDecimal("350.00");
  private static final BigDecimal FEE = new BigDecimal("2.50");
  private static final BigDecimal TOTAL = new BigDecimal("352.50");
  private static final String WALLET_CODE = "WALLET-9002";
  private static final String PAYMENT_REF = "PAY-9002";

  @Mock private IdempotencyService idempotencyService;
  @Mock private FraudRequestBuilder fraudRequestBuilder;
  @Mock private WalletHoldAndCommissionService walletHoldService;
  @Mock private BillerPort billerPort;
  @Mock private ApplicationEventPublisher eventPublisher;
  @Mock private PaymentRepository paymentRepository;
  @Mock private paylink.payments.PaymentLookupPort paymentLookupPort;
  @Mock private PaymentSettlementService settlementService;

  private final List<PaymentStateHistoryEntity> recordedHistory = new java.util.ArrayList<>();

  private PaymentService paymentService;
  private UnknownPaymentReconciliationJob reconciliationJob;
  private PaymentEntity payment;

  @BeforeEach
  void setUp() {
    payment =
        new PaymentEntity(
            PAYMENT_REF,
            "idem-9002",
            UUID.randomUUID(),
            "ELECTRO_CO",
            "METER-9002",
            BILL,
            FEE,
            TOTAL,
            "EGP");
    payment.setWalletCode(WALLET_CODE);
    payment.setAccountId(UUID.randomUUID());

    paymentService =
        new PaymentService(
            idempotencyService,
            fraudRequestBuilder,
            walletHoldService,
            new PaymentStateRegistry(),
            (entity, from, to, reason, at) -> {
              PaymentStateHistoryEntity entry =
                  new PaymentStateHistoryEntity(
                      entity.getId(), entity.getPaymentRef(), from, to, reason, at);
              recordedHistory.add(entry);
              return entry;
            },
            billerPort,
            eventPublisher,
            paymentRepository);

    reconciliationJob =
        new UnknownPaymentReconciliationJob(
            (status, cutoff) -> List.of(payment), paymentLookupPort, billerPort, settlementService);

    lenient()
        .when(idempotencyService.reserveOrReplay(anyString(), anyString(), anyString()))
        .thenReturn(IdempotencyService.ReservationResult.acquired());
    // Capture the entity the service saves so the assertions check the REAL payment, not the
    // template we built in this test.
    lenient()
        .when(paymentRepository.save(any(PaymentEntity.class)))
        .thenAnswer(
            inv -> {
              payment = inv.getArgument(0);
              return payment;
            });
    lenient()
        .when(walletHoldService.holdFunds(anyString(), any(BigDecimal.class), anyString()))
        .thenReturn(new WalletOperationResult(WALLET_CODE, "TX-H", TOTAL, BigDecimal.ZERO, TOTAL));
  }

  private ProcessPaymentCommand command() {
    return new ProcessPaymentCommand(
        PAYMENT_REF,
        "idem-9002",
        "hash-9002",
        payment.getAccountId(),
        payment.getWalletId(),
        WALLET_CODE,
        null,
        null,
        "ELECTRO_CO",
        "METER-9002",
        BILL,
        FEE,
        "EGP",
        Instant.now());
  }

  private void stubBillerTimeout() {
    // ElectroCo answering in 12s against the allowed 10s: the port's contract is to throw
    // TimeoutException once the allowed timeout is exceeded.
    try {
      when(billerPort.submitPayment(any())).thenThrow(new TimeoutException("12s > 10s"));
    } catch (TimeoutException cannotHappen) {
      throw new AssertionError(cannotHappen);
    }
  }

  @Test
  @DisplayName(
      "Test 2A - Biller slower than 10s moves the payment to UNKNOWN, keeps 352.50 EGP held and"
          + " schedules re-queries at 1, 5 and 15 minutes")
  void billerTimeoutMovesPaymentToUnknownAndSchedulesRetries() throws Exception {
    when(fraudRequestBuilder.evaluateAndEnforceVelocityBlock(any(), any(), any(), any(), any()))
        .thenReturn(FraudCheckResult.allow());
    stubBillerTimeout();

    PaymentService.PaymentProcessResult result = paymentService.processPayment(command());

    // 1. State is UNKNOWN (never Failed or Refunded directly on timeout)
    assertEquals(PaymentStatus.UNKNOWN, result.status());
    assertEquals(PaymentStatus.UNKNOWN, payment.getStatus());

    // 2. History records SENT_TO_BILLER -> UNKNOWN
    PaymentStateHistoryEntity last = recordedHistory.get(recordedHistory.size() - 1);
    assertEquals(PaymentStatus.SENT_TO_BILLER, last.getFromState());
    assertEquals(PaymentStatus.UNKNOWN, last.getToState());

    // 3. The payment is persisted with the first retry scheduled (previously next_retry_at was
    // never stored, so the re-query job could never pick the payment up)
    verify(paymentRepository, times(2)).save(any(PaymentEntity.class));
    assertNotNull(payment.getNextRetryAt());

    // 4. Held 352.50 EGP is preserved: no capture and no release
    verify(walletHoldService, times(1)).holdFunds(anyString(), eq(TOTAL), anyString());
    verify(walletHoldService, never())
        .captureHoldWithAgentCommission(anyString(), any(), any(), any(), any(), anyString());
    verify(walletHoldService, never()).releaseHold(anyString(), any(), anyString());

    // 5. Customer "still processing" notification event with the 1/5/15m schedule
    ArgumentCaptor<PaymentProcessingEvent> eventCaptor =
        ArgumentCaptor.forClass(PaymentProcessingEvent.class);
    verify(eventPublisher, times(1)).publishEvent(eventCaptor.capture());
    PaymentProcessingEvent event = eventCaptor.getValue();
    List<Instant> retries = event.scheduledRetries();
    assertEquals(3, retries.size());
    assertEquals(Duration.ofMinutes(4), Duration.between(retries.get(0), retries.get(1)));
    assertEquals(Duration.ofMinutes(10), Duration.between(retries.get(1), retries.get(2)));
    assertEquals(event.nextRetryAt(), retries.get(0));
    assertEquals(payment.getNextRetryAt(), retries.get(0));

    // 6. No failure event: UNKNOWN is not a failure and must not auto-refund
    verify(eventPublisher, never()).publishEvent(any(PaymentFailedEvent.class));
  }

  @Test
  @DisplayName(
      "Test 2B - Re-query at 1m confirms the biller: the payment completes through the settlement"
          + " service using the WALLET CODE (regression: the old code passed the meter number)")
  void firstRequeryConfirmsPaymentAndSettlesWithWalletCode() throws Exception {
    when(fraudRequestBuilder.evaluateAndEnforceVelocityBlock(any(), any(), any(), any(), any()))
        .thenReturn(FraudCheckResult.allow());
    stubBillerTimeout();
    paymentService.processPayment(command());

    when(paymentLookupPort.loadPaymentWithLock(PAYMENT_REF)).thenReturn(Optional.of(payment));
    when(billerPort.queryPaymentStatus(PAYMENT_REF, "ELECTRO_CO"))
        .thenReturn(new BillerPaymentResponse(BillerOutcome.CONFIRMED, "confirmed on re-query"));

    Instant retryAt = payment.getNextRetryAt();
    reconciliationJob.reconcileSinglePayment(PAYMENT_REF, retryAt.plusSeconds(1));

    // Settled through the settlement service with the wallet code, NOT the customer/meter ref
    verify(settlementService)
        .settlePaymentOutcome(
            eq(PAYMENT_REF),
            eq(WALLET_CODE),
            any(),
            any(),
            eq(TOTAL),
            eq(FEE),
            eq("EGP"),
            anyString(),
            eq("ELECTRO_CO"),
            eq(true),
            contains("retry #1"));
    assertNull(payment.getNextRetryAt());
  }

  @Test
  @DisplayName("Test 2C - Re-query still pending: attempt is recorded and next retry scheduled")
  void stillPendingRequeryIncrementsRetryCountAndSchedulesNextAttempt() throws Exception {
    when(fraudRequestBuilder.evaluateAndEnforceVelocityBlock(any(), any(), any(), any(), any()))
        .thenReturn(FraudCheckResult.allow());
    stubBillerTimeout();
    paymentService.processPayment(command());

    when(paymentLookupPort.loadPaymentWithLock(PAYMENT_REF)).thenReturn(Optional.of(payment));
    when(billerPort.queryPaymentStatus(PAYMENT_REF, "ELECTRO_CO"))
        .thenReturn(new BillerPaymentResponse(BillerOutcome.TIMEOUT, "still pending"));

    reconciliationJob.reconcileSinglePayment(PAYMENT_REF, payment.getNextRetryAt().plusSeconds(1));

    assertEquals(1, payment.getRetryCount());
    assertEquals(PaymentStatus.UNKNOWN, payment.getStatus());
    assertNotNull(payment.getNextRetryAt());
    verify(settlementService, never())
        .settlePaymentOutcome(
            anyString(),
            anyString(),
            any(),
            any(),
            any(),
            any(),
            anyString(),
            anyString(),
            anyString(),
            anyBoolean(),
            anyString());
  }

  @Test
  @DisplayName(
      "Test 2D - After 1m/5m/15m retries are exhausted the payment STAYS UNKNOWN with funds held"
          + " (manual reconciliation; never auto-refunded)")
  void exhaustedRetriesKeepPaymentUnknownWithoutAutoRefund() throws Exception {
    when(fraudRequestBuilder.evaluateAndEnforceVelocityBlock(any(), any(), any(), any(), any()))
        .thenReturn(FraudCheckResult.allow());
    stubBillerTimeout();
    paymentService.processPayment(command());

    payment.setRetryCount(3); // all three automated attempts already made
    payment.setNextRetryAt(null);
    when(paymentLookupPort.loadPaymentWithLock(PAYMENT_REF)).thenReturn(Optional.of(payment));

    reconciliationJob.reconcileSinglePayment(PAYMENT_REF, Instant.now().plusSeconds(30));

    assertEquals(PaymentStatus.UNKNOWN, payment.getStatus());
    verify(billerPort, never()).queryPaymentStatus(anyString(), anyString());
    verify(walletHoldService, never()).releaseHold(anyString(), any(), anyString());
    verify(settlementService, never())
        .settlePaymentOutcome(
            anyString(),
            anyString(),
            any(),
            any(),
            any(),
            any(),
            anyString(),
            anyString(),
            anyString(),
            anyBoolean(),
            anyString());
  }

  @Test
  @DisplayName(
      "Test 2E - Guardrail: a direct UNKNOWN -> REFUNDED transition is rejected by the state"
          + " machine (refund requires support approval on a COMPLETED/FAILED payment)")
  void unknownToRefundedTransitionIsRejected() {
    payment.setStatus(PaymentStatus.UNKNOWN);
    PaymentContext context =
        new PaymentContext(payment, new PaymentStateRegistry(), (e, f, t, r, at) -> null);
    assertThrows(
        InvalidPaymentStateTransitionException.class, () -> context.markRefunded("manual refund"));
  }
}
