package paylink.refunds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import paylink.accounts.entity.UserEntity;
import paylink.admin.service.AuditLogService;
import paylink.payments.PaymentLookupPort;
import paylink.payments.entity.PaymentEntity;
import paylink.payments.state.PaymentStateRegistry;
import paylink.payments.state.PaymentStatus;
import paylink.refunds.dto.CreateRefundRequest;
import paylink.refunds.dto.RefundResponse;
import paylink.refunds.dto.ReviewRefundRequest;
import paylink.refunds.service.RefundService;
import paylink.refunds.service.RefundService.ReviewerLookupPort;
import paylink.refunds.service.RefundService.WalletRefundPort;

/**
 * FR-27: a customer can request a refund of a COMPLETED payment; support approves or rejects it.
 * Phase 2 gap: RefundService had no test coverage at all (the JaCoCo 70% gate could never pass).
 */
@ExtendWith(MockitoExtension.class)
class RefundServiceTest {

  private static final String PAYMENT_REF = "PAY-R1";
  private static final String WALLET_CODE = "WALLET-R1";
  private static final BigDecimal TOTAL = new BigDecimal("352.50");

  @Mock private RefundRequestRepository refundRequestRepository;
  @Mock private PaymentLookupPort paymentLookupPort;
  @Mock private WalletRefundPort walletRefundPort;
  @Mock private AuditLogService auditLogService;
  @Mock private ReviewerLookupPort reviewerLookupPort;

  private final Map<UUID, RefundRequestEntity> refundStore = new HashMap<>();

  private RefundService refundService;
  private PaymentEntity completedPayment;

  @BeforeEach
  void setUp() {
    refundService =
        new RefundService(
            refundRequestRepository,
            paymentLookupPort,
            new PaymentStateRegistry(),
            (payment, from, to, reason, at) -> null,
            walletRefundPort,
            auditLogService,
            reviewerLookupPort);

    completedPayment =
        new PaymentEntity(
            PAYMENT_REF,
            "idem-r1",
            UUID.randomUUID(),
            "ELECTRO_CO",
            "METER-1",
            new BigDecimal("350.00"),
            new BigDecimal("2.50"),
            TOTAL,
            "EGP");
    completedPayment.setStatus(PaymentStatus.COMPLETED);
    completedPayment.setWalletCode(WALLET_CODE);
    // RefundRequestEntity requires the payment's persisted id; assign one for this unit test
    // (the @GeneratedValue UUID is normally assigned by JPA on insert).
    forceId(completedPayment, UUID.randomUUID());

    lenient()
        .when(paymentLookupPort.findByPaymentRef(PAYMENT_REF))
        .thenReturn(Optional.of(completedPayment));
    lenient()
        .when(paymentLookupPort.loadPaymentWithLock(PAYMENT_REF))
        .thenReturn(Optional.of(completedPayment));
    lenient()
        .when(refundRequestRepository.saveAndFlush(any(RefundRequestEntity.class)))
        .thenAnswer(
            inv -> {
              RefundRequestEntity entity = inv.getArgument(0);
              if (entity.getId() == null) {
                forceRefundId(entity, UUID.randomUUID());
              }
              refundStore.put(entity.getId(), entity);
              return entity;
            });
    lenient()
        .when(refundRequestRepository.findById(any(UUID.class)))
        .thenAnswer(inv -> Optional.ofNullable(refundStore.get(inv.<UUID>getArgument(0))));
    lenient().when(reviewerLookupPort.findReviewer(anyString())).thenReturn(mock(UserEntity.class));
  }

  @Test
  @DisplayName("A refund request can only be created for a COMPLETED payment")
  void createRefundRequiresCompletedPayment() {
    completedPayment.setStatus(PaymentStatus.FUNDS_HELD);
    assertThrows(
        IllegalStateException.class,
        () ->
            refundService.createRefundRequest(
                PAYMENT_REF, new CreateRefundRequest("customer-1", "wrong bill")));

    completedPayment.setStatus(PaymentStatus.COMPLETED);
    RefundResponse response =
        refundService.createRefundRequest(
            PAYMENT_REF, new CreateRefundRequest("customer-1", "charged twice"));
    assertEquals(RefundStatus.PENDING, response.status());
    assertEquals(PAYMENT_REF, response.paymentRef());
    assertEquals(0, TOTAL.compareTo(response.refundAmount()));
  }

  @Test
  @DisplayName("Only one PENDING refund request may exist per payment")
  void duplicatePendingRequestIsRejected() {
    when(refundRequestRepository.existsByPaymentRefAndStatus(PAYMENT_REF, RefundStatus.PENDING))
        .thenReturn(true);
    assertThrows(
        IllegalStateException.class,
        () ->
            refundService.createRefundRequest(
                PAYMENT_REF, new CreateRefundRequest("customer-1", "charged twice")));
  }

  @Test
  @DisplayName(
      "Approving moves the payment COMPLETED -> REFUNDED, credits the wallet by WALLET CODE and"
          + " writes an audit entry")
  void approveCreditsWalletAndMarksRefunded() {
    RefundResponse request =
        refundService.createRefundRequest(
            PAYMENT_REF, new CreateRefundRequest("customer-1", "charged twice"));

    RefundResponse approved =
        refundService.approveRefund(
            request.id(), new ReviewRefundRequest("reviewer-1", "verified double charge"));

    assertEquals(RefundStatus.APPROVED, approved.status());
    assertEquals(PaymentStatus.REFUNDED, completedPayment.getStatus());

    // Wallet credited with the payment total, keyed by the wallet CODE stored on the payment
    verify(walletRefundPort)
        .creditRefund(
            eq(WALLET_CODE), eq(TOTAL), eq("EGP"), eq(PAYMENT_REF), contains("reviewer-1"));
    verify(auditLogService)
        .record(any(), eq("REFUND_APPROVED"), eq("REFUND_REQUEST"), anyString(), any(), any());
  }

  @Test
  @DisplayName("Approving fails when the payment is no longer COMPLETED (already refunded)")
  void approveFailsWhenPaymentAlreadyRefunded() {
    RefundResponse request =
        refundService.createRefundRequest(
            PAYMENT_REF, new CreateRefundRequest("customer-1", "charged twice"));
    completedPayment.setStatus(PaymentStatus.REFUNDED);

    assertThrows(
        IllegalStateException.class,
        () ->
            refundService.approveRefund(
                request.id(), new ReviewRefundRequest("reviewer-1", "late approval")));
    verify(walletRefundPort, never())
        .creditRefund(anyString(), any(), anyString(), anyString(), anyString());
  }

  @Test
  @DisplayName("Rejecting requires a review note and keeps the payment COMPLETED")
  void rejectRequiresNoteAndKeepsPayment() {
    RefundResponse request =
        refundService.createRefundRequest(
            PAYMENT_REF, new CreateRefundRequest("customer-1", "wrong bill"));

    assertThrows(
        IllegalArgumentException.class,
        () ->
            refundService.rejectRefund(request.id(), new ReviewRefundRequest("reviewer-1", null)));

    RefundResponse rejected =
        refundService.rejectRefund(
            request.id(), new ReviewRefundRequest("reviewer-1", "bill was correct"));
    assertEquals(RefundStatus.REJECTED, rejected.status());
    assertEquals(PaymentStatus.COMPLETED, completedPayment.getStatus());
    assertTrue(refundStore.get(request.id()).getReviewedAt() != null);
    verify(walletRefundPort, never())
        .creditRefund(anyString(), any(), anyString(), anyString(), anyString());
  }

  private static void forceId(PaymentEntity payment, UUID id) {
    try {
      java.lang.reflect.Field field = PaymentEntity.class.getDeclaredField("id");
      field.setAccessible(true);
      field.set(payment, id);
    } catch (ReflectiveOperationException ex) {
      throw new IllegalStateException(ex);
    }
  }

  private static void forceRefundId(RefundRequestEntity refund, UUID id) {
    try {
      java.lang.reflect.Field field = RefundRequestEntity.class.getDeclaredField("id");
      field.setAccessible(true);
      field.set(refund, id);
    } catch (ReflectiveOperationException ex) {
      throw new IllegalStateException(ex);
    }
  }
}
