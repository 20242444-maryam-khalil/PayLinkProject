package paylink.payments;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import paylink.fraud.FraudCheckResult;
import paylink.fraud.FraudRequestBuilder;
import paylink.payments.entity.PaymentEntity;
import paylink.payments.idempotency.IdempotencyConflictException;
import paylink.payments.idempotency.IdempotencyRecordEntity;
import paylink.payments.idempotency.IdempotencyRecordRepository;
import paylink.payments.idempotency.IdempotencyService;
import paylink.payments.repository.PaymentRepository;
import paylink.payments.service.PaymentService;
import paylink.payments.service.PaymentService.BillerOutcome;
import paylink.payments.service.PaymentService.BillerPaymentResponse;
import paylink.payments.service.PaymentService.BillerPort;
import paylink.payments.service.PaymentService.ProcessPaymentCommand;
import paylink.payments.state.PaymentStateRegistry;
import paylink.payments.state.PaymentStatus;
import paylink.wallet.service.WalletHoldAndCommissionService;
import paylink.wallet.service.WalletOperationResult;

/**
 * Hard case 1 (FR-10): a duplicate or retried payment with the same Idempotency-Key is charged
 * exactly once and replays the stored response.
 *
 * <p>Phase 2 gap: the previous version of this file mocked its own test-local ports, so the real
 * PaymentService and IdempotencyService orchestration was never executed. This version drives the
 * REAL PaymentService with the REAL IdempotencyService (over an in-memory repository) — deleting
 * either class would fail these tests.
 */
@ExtendWith(MockitoExtension.class)
class HardCase1IdempotencyTest {

  private static final BigDecimal BILL = new BigDecimal("350.00");
  private static final BigDecimal FEE = new BigDecimal("2.50");
  private static final BigDecimal TOTAL = new BigDecimal("352.50");

  @Mock private IdempotencyRecordRepository idempotencyRecordRepository;
  @Mock private FraudRequestBuilder fraudRequestBuilder;
  @Mock private WalletHoldAndCommissionService walletHoldService;
  @Mock private BillerPort billerPort;
  @Mock private ApplicationEventPublisher eventPublisher;
  @Mock private PaymentRepository paymentRepository;

  private final Map<String, IdempotencyRecordEntity> idempotencyStore = new ConcurrentHashMap<>();

  private PaymentService paymentService;

  @BeforeEach
  void setUp() {
    IdempotencyService idempotencyService = new IdempotencyService(idempotencyRecordRepository);

    // In-memory stateful repository backing the real IdempotencyService
    lenient()
        .when(idempotencyRecordRepository.findByIdempotencyKey(anyString()))
        .thenAnswer(inv -> Optional.ofNullable(idempotencyStore.get(inv.<String>getArgument(0))));
    lenient()
        .when(idempotencyRecordRepository.saveAndFlush(any(IdempotencyRecordEntity.class)))
        .thenAnswer(
            inv -> {
              IdempotencyRecordEntity entity = inv.getArgument(0);
              idempotencyStore.put(entity.getIdempotencyKey(), entity);
              return entity;
            });
    lenient()
        .when(paymentRepository.save(any(PaymentEntity.class)))
        .thenAnswer(inv -> inv.getArgument(0));

    paymentService =
        new PaymentService(
            idempotencyService,
            fraudRequestBuilder,
            walletHoldService,
            new PaymentStateRegistry(),
            (payment, from, to, reason, at) -> null,
            billerPort,
            eventPublisher,
            paymentRepository);
  }

  private ProcessPaymentCommand command(
      String idempotencyKey, String requestHash, String paymentRef) {
    return new ProcessPaymentCommand(
        paymentRef,
        idempotencyKey,
        requestHash,
        UUID.randomUUID(),
        UUID.randomUUID(),
        "WALLET-9001",
        null,
        null,
        "ELECTRO_CO",
        "METER-9001",
        BILL,
        FEE,
        "EGP",
        Instant.now());
  }

  private void stubHappyPath() throws Exception {
    when(fraudRequestBuilder.evaluateAndEnforceVelocityBlock(any(), any(), any(), any(), any()))
        .thenReturn(FraudCheckResult.allow());
    lenient()
        .when(walletHoldService.holdFunds(anyString(), any(BigDecimal.class), anyString()))
        .thenReturn(
            new WalletOperationResult("WALLET-9001", "TX-H", TOTAL, BigDecimal.ZERO, TOTAL));
    lenient()
        .when(
            walletHoldService.captureHoldWithAgentCommission(
                anyString(),
                any(),
                any(),
                any(BigDecimal.class),
                any(BigDecimal.class),
                anyString()))
        .thenReturn(
            new WalletOperationResult("WALLET-9001", "TX-C", TOTAL, BigDecimal.ZERO, TOTAL));
    when(billerPort.submitPayment(any()))
        .thenReturn(new BillerPaymentResponse(BillerOutcome.CONFIRMED, "ElectroCo confirmed"));
  }

  @Test
  @DisplayName(
      "Test 1A - Duplicate Idempotency-Key replays the stored response and charges the wallet"
          + " exactly once (no double charge)")
  void duplicateIdempotencyKeyReturnsOriginalResultWithoutDoubleCharge() throws Exception {
    stubHappyPath();
    ProcessPaymentCommand cmd = command("idem-9001", "hash-9001", "PAY-9001");

    PaymentService.PaymentProcessResult first = paymentService.processPayment(cmd);
    PaymentService.PaymentProcessResult second =
        paymentService.processPayment(command("idem-9001", "hash-9001", "PAY-9001"));

    assertEquals(PaymentStatus.COMPLETED, first.status());
    assertFalse(first.duplicate());

    // Replay: same stored response, flagged as duplicate
    assertTrue(second.duplicate());
    assertEquals(first.paymentRef(), second.paymentRef());
    assertEquals(first.status(), second.status());
    assertEquals(first.message(), second.message());

    // Exactly ONE wallet hold and ONE biller submission: no double charge
    verify(walletHoldService, times(1)).holdFunds(anyString(), any(BigDecimal.class), anyString());
    verify(billerPort, times(1)).submitPayment(any());
  }

  @Test
  @DisplayName("Test 1B - Reusing the key with a DIFFERENT payload is rejected with a 409 conflict")
  void sameKeyDifferentPayloadThrowsConflict() throws Exception {
    stubHappyPath();
    paymentService.processPayment(command("idem-9002", "hash-A", "PAY-9002"));

    assertThrows(
        IdempotencyConflictException.class,
        () -> paymentService.processPayment(command("idem-9002", "hash-B", "PAY-9002")));
  }

  @Test
  @DisplayName("Test 1C - A concurrent request while the first is still IN_PROGRESS gets a 409")
  void inProgressKeyConflictsForConcurrentRequest() {
    IdempotencyRecordEntity inProgress =
        new IdempotencyRecordEntity(
            "idem-9003",
            "hash-9003",
            "PAY-9003",
            PaymentStatus.INITIATED,
            IdempotencyService.IN_PROGRESS_PAYLOAD);
    idempotencyStore.put("idem-9003", inProgress);

    assertThrows(
        IdempotencyConflictException.class,
        () -> paymentService.processPayment(command("idem-9003", "hash-9003", "PAY-9003")));
  }
}
