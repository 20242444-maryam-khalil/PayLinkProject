package paylink.fraud;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import paylink.fraud.FraudRequestBuilder.FraudAccountSnapshot;
import paylink.fraud.FraudRequestBuilder.FraudAccountSnapshotPort;
import paylink.fraud.FraudRequestBuilder.FraudPaymentHistoryPort;
import paylink.fraud.chain.FraudCheckChain;
import paylink.fraud.entity.FraudAccountSnapshotEntity;
import paylink.fraud.repository.FraudAccountSnapshotRepository;
import paylink.payments.integration.StubBillerAdapter;
import paylink.payments.repository.PaymentRepository;
import paylink.payments.service.PaymentService.BillerOutcome;
import paylink.payments.service.PaymentService.BillerPaymentRequest;

/**
 * Unit tests for the Phase 2 fraud wiring fixes: FraudRequestBuilder (velocity block enforcement,
 * FR-19), the persisted fraud account snapshot adapter, the real payment history adapter
 * (FR-18/FR-19 inputs), and the stub biller used until Member 3's integration lands.
 */
@ExtendWith(MockitoExtension.class)
class FraudWiringTest {

  @Mock private FraudAccountSnapshotPort accountSnapshotPort;
  @Mock private FraudPaymentHistoryPort paymentHistoryPort;
  @Mock private FraudCheckChain fraudCheckChain;
  @Mock private FraudAccountSnapshotRepository snapshotRepository;

  private FraudRequestBuilder builder() {
    return new FraudRequestBuilder(
        accountSnapshotPort,
        paymentHistoryPort,
        fraudCheckChain,
        new FraudThresholds(
            new BigDecimal("5.00"),
            new BigDecimal("10000.00"),
            new BigDecimal("5000.00"),
            new BigDecimal("30000.00"),
            5,
            Duration.ofSeconds(60),
            Duration.ofMinutes(10)));
  }

  private static FraudAccountSnapshot verifiedAccount(boolean blocked, Instant blockedUntil) {
    return new FraudAccountSnapshot(AccountVerificationTier.VERIFIED, blocked, blockedUntil);
  }

  @Test
  @DisplayName("Velocity rejection (FR-19) persists a 10-minute block on the account")
  void velocityRejectionPersistsTemporaryBlock() {
    Instant evaluatedAt = Instant.parse("2026-12-18T10:00:00Z");
    when(accountSnapshotPort.loadAccountSnapshot(any())).thenReturn(verifiedAccount(false, null));
    when(fraudCheckChain.evaluate(any()))
        .thenReturn(
            FraudCheckResult.rejectedWithTemporaryBlock(
                "VELOCITY_LIMIT_EXCEEDED", "more than 5 payments in 60 seconds"));

    FraudCheckResult result =
        builder()
            .evaluateAndEnforceVelocityBlock(
                UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("100.00"), "EGP", evaluatedAt);

    assertFalse(result.approved());
    verify(accountSnapshotPort)
        .persistBlockedUntil(any(), eq(evaluatedAt.plus(Duration.ofMinutes(10))));
  }

  @Test
  @DisplayName("An approved payment never writes a block")
  void approvedPaymentDoesNotBlockAccount() {
    when(accountSnapshotPort.loadAccountSnapshot(any())).thenReturn(verifiedAccount(false, null));
    when(fraudCheckChain.evaluate(any())).thenReturn(FraudCheckResult.allow());

    FraudCheckResult result =
        builder()
            .evaluateAndEnforceVelocityBlock(
                UUID.randomUUID(),
                UUID.randomUUID(),
                new BigDecimal("100.00"),
                "EGP",
                Instant.now());

    assertTrue(result.approved());
    verify(accountSnapshotPort, never()).persistBlockedUntil(any(), any());
  }

  @Test
  @DisplayName(
      "buildRequest loads tier, block state, daily spend and velocity window from the ports")
  void buildRequestLoadsFraudInputsFromPorts() {
    Instant evaluatedAt = Instant.parse("2026-12-18T10:00:00Z");
    UUID accountId = UUID.randomUUID();
    when(accountSnapshotPort.loadAccountSnapshot(accountId))
        .thenReturn(verifiedAccount(true, evaluatedAt.plusSeconds(30)));
    when(paymentHistoryPort.sumCompletedOrHeldAmountSince(eq(accountId), any(), any()))
        .thenReturn(new BigDecimal("4500.00"));
    when(paymentHistoryPort.findPaymentTimestampsSince(eq(accountId), any(), any()))
        .thenReturn(List.of(evaluatedAt.minusSeconds(30)));

    FraudCheckRequest request =
        builder()
            .buildRequest(
                accountId, UUID.randomUUID(), new BigDecimal("600.00"), "EGP", evaluatedAt);

    assertEquals(AccountVerificationTier.VERIFIED, request.verificationTier());
    assertTrue(request.accountBlocked()); // blocked_until is still in the future
    assertEquals(0, new BigDecimal("4500.00").compareTo(request.spentTodayAmount()));
    assertEquals(1, request.recentPaymentTimestamps().size());
  }

  @Test
  @DisplayName("Snapshot adapter: unknown accounts default to BASIC and not blocked")
  void snapshotAdapterDefaultsToBasic() {
    JpaFraudAccountSnapshotAdapter adapter = new JpaFraudAccountSnapshotAdapter(snapshotRepository);
    UUID accountId = UUID.randomUUID();
    when(snapshotRepository.findById(accountId)).thenReturn(Optional.empty());

    FraudAccountSnapshot snapshot = adapter.loadAccountSnapshot(accountId);

    assertEquals(AccountVerificationTier.BASIC, snapshot.verificationTier());
    assertFalse(snapshot.permanentlyBlocked());
  }

  @Test
  @DisplayName("Snapshot adapter: existing rows are returned and blocks are upserted")
  void snapshotAdapterUpsertsBlocks() {
    JpaFraudAccountSnapshotAdapter adapter = new JpaFraudAccountSnapshotAdapter(snapshotRepository);
    UUID accountId = UUID.randomUUID();
    FraudAccountSnapshotEntity existing =
        new FraudAccountSnapshotEntity(accountId, AccountVerificationTier.VERIFIED);
    when(snapshotRepository.findById(accountId)).thenReturn(Optional.of(existing));

    FraudAccountSnapshot snapshot = adapter.loadAccountSnapshot(accountId);
    assertEquals(AccountVerificationTier.VERIFIED, snapshot.verificationTier());

    Instant blockedUntil = Instant.now().plus(Duration.ofMinutes(10));
    adapter.persistBlockedUntil(accountId, blockedUntil);
    assertEquals(blockedUntil, existing.getBlockedUntil());
    verify(snapshotRepository).save(existing);
  }

  @Test
  @DisplayName(
      "History adapter returns the summed spend and the payment timestamps from the repository")
  void historyAdapterSumsCountedStatuses() {
    PaymentRepository paymentRepository = mock(PaymentRepository.class);
    FraudPaymentHistoryAdapter adapter = new FraudPaymentHistoryAdapter(paymentRepository);
    UUID accountId = UUID.randomUUID();
    Instant since = Instant.now().minus(Duration.ofDays(1));
    when(paymentRepository.sumTotalAmountByAccountIdAndStatusesSince(
            eq(accountId), anyCollection(), eq(since)))
        .thenReturn(new BigDecimal("4500.00"));
    when(paymentRepository.findByAccountIdAndCreatedAtAfter(eq(accountId), eq(since)))
        .thenReturn(List.of());

    BigDecimal spend = adapter.sumCompletedOrHeldAmountSince(accountId, null, since);
    List<Instant> timestamps = adapter.findPaymentTimestampsSince(accountId, null, since);

    assertEquals(0, new BigDecimal("4500.00").compareTo(spend));
    assertTrue(timestamps.isEmpty());
  }

  @Test
  @DisplayName("Stub biller: TIMEOUT billers exceed the timeout, AQUA_CO refuses, others confirm")
  void stubBillerBehaviours() throws Exception {
    StubBillerAdapter stub = new StubBillerAdapter(0);
    BillerPaymentRequest request =
        new BillerPaymentRequest(
            "PAY-1",
            "ELECTRO_CO",
            "METER-1",
            new BigDecimal("350.00"),
            "EGP",
            Duration.ofSeconds(10));

    assertThrows(
        TimeoutException.class, () -> stub.submitPayment(requestWithBiller("ELECTRO_CO_TIMEOUT")));

    assertEquals(BillerOutcome.REFUSED, stub.submitPayment(requestWithBiller("AQUA_CO")).outcome());
    assertEquals(BillerOutcome.CONFIRMED, stub.submitPayment(request).outcome());

    assertEquals(BillerOutcome.CONFIRMED, stub.queryPaymentStatus("PAY-1", "ELECTRO_CO").outcome());
    assertEquals(
        BillerOutcome.TIMEOUT, stub.queryPaymentStatus("PAY-1", "ELECTRO_CO_TIMEOUT").outcome());
  }

  private static BillerPaymentRequest requestWithBiller(String billerCode) {
    return new BillerPaymentRequest(
        "PAY-1", billerCode, "METER-1", new BigDecimal("350.00"), "EGP", Duration.ofSeconds(10));
  }
}
