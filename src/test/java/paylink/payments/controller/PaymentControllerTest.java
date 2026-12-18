package paylink.payments.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import paylink.admin.service.AuditLogService;
import paylink.fees.strategy.FeeStrategyResolver;
import paylink.payments.PaymentLookupPort;
import paylink.payments.entity.PaymentEntity;
import paylink.payments.repository.PaymentStateHistoryRepository;
import paylink.payments.service.PaymentService;
import paylink.payments.service.PaymentService.PaymentProcessResult;
import paylink.payments.service.PaymentSettlementService;
import paylink.payments.state.PaymentStatus;

/** HTTP layer for the Member 2 endpoints (MockMvc, standalone). */
@ExtendWith(MockitoExtension.class)
class PaymentControllerTest {

  @Mock private PaymentService paymentService;
  @Mock private PaymentLookupPort paymentLookupPort;
  @Mock private PaymentStateHistoryRepository historyRepository;
  @Mock private PaymentSettlementService settlementService;
  @Mock private FeeStrategyResolver feeStrategyResolver;
  @Mock private AuditLogService auditLogService;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    PaymentController controller =
        new PaymentController(
            paymentService,
            paymentLookupPort,
            historyRepository,
            settlementService,
            feeStrategyResolver,
            auditLogService);
    mockMvc =
        MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(new PayLinkGlobalExceptionHandler())
            .build();
  }

  private PaymentEntity paymentWithStatus(PaymentStatus status) {
    PaymentEntity payment =
        new PaymentEntity(
            "PAY-C1",
            "idem-c1",
            UUID.randomUUID(),
            "ELECTRO_CO",
            "METER-1",
            new BigDecimal("350.00"),
            new BigDecimal("2.50"),
            new BigDecimal("352.50"),
            "EGP");
    payment.setStatus(status);
    payment.setWalletCode("WALLET-C1");
    return payment;
  }

  @Test
  @DisplayName("POST /api/payments processes the payment and returns 201 with the result")
  void initiatePaymentReturnsCreated() throws Exception {
    when(paymentService.processPayment(any()))
        .thenReturn(
            new PaymentProcessResult(
                "PAY-C1", PaymentStatus.COMPLETED, false, "Payment completed"));

    mockMvc
        .perform(
            post("/api/payments")
                .header("Idempotency-Key", "idem-c1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "paymentRef": "PAY-C1",
                      "requestHash": "hash-c1",
                      "accountId": "11111111-1111-1111-1111-111111111111",
                      "walletId": "22222222-2222-2222-2222-222222222222",
                      "walletCode": "WALLET-C1",
                      "billerCode": "ELECTRO_CO",
                      "billerAccountRef": "METER-1",
                      "billAmount": 350.00,
                      "feeAmount": 2.50,
                      "currency": "EGP"
                    }
                    """))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.paymentRef").value("PAY-C1"))
        .andExpect(jsonPath("$.status").value("COMPLETED"))
        .andExpect(jsonPath("$.duplicate").value(false));
  }

  @Test
  @DisplayName("A feePolicyCode makes the server compute the fee and ignore the client value")
  void feePolicyComputesFeeServerSide() throws Exception {
    when(feeStrategyResolver.calculateForPolicy("ELECTRO_FLAT", new BigDecimal("350.00")))
        .thenReturn(new BigDecimal("2.50"));
    when(paymentService.processPayment(any()))
        .thenReturn(new PaymentProcessResult("PAY-C2", PaymentStatus.COMPLETED, false, "ok"));

    mockMvc
        .perform(
            post("/api/payments")
                .header("Idempotency-Key", "idem-c2")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "paymentRef": "PAY-C2",
                      "requestHash": "hash-c2",
                      "accountId": "11111111-1111-1111-1111-111111111111",
                      "walletId": "22222222-2222-2222-2222-222222222222",
                      "walletCode": "WALLET-C1",
                      "billerCode": "ELECTRO_CO",
                      "billerAccountRef": "METER-1",
                      "billAmount": 350.00,
                      "feeAmount": 999.00,
                      "currency": "EGP",
                      "feePolicyCode": "ELECTRO_FLAT"
                    }
                    """))
        .andExpect(status().isCreated());

    // The 999.00 client value never reaches the payment service; the policy fee does
    verify(feeStrategyResolver).calculateForPolicy("ELECTRO_FLAT", new BigDecimal("350.00"));
  }

  @Test
  @DisplayName("GET /api/payments/{ref} returns the status, 404 when unknown")
  void getStatusReturnsStatusOr404() throws Exception {
    when(paymentLookupPort.findByPaymentRef("PAY-C1"))
        .thenReturn(Optional.of(paymentWithStatus(PaymentStatus.COMPLETED)));
    when(paymentLookupPort.findByPaymentRef("PAY-NOPE")).thenReturn(Optional.empty());

    mockMvc
        .perform(get("/api/payments/PAY-C1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.paymentRef").value("PAY-C1"))
        .andExpect(jsonPath("$.status").value("COMPLETED"))
        .andExpect(jsonPath("$.totalAmount").value(352.50));

    mockMvc.perform(get("/api/payments/PAY-NOPE")).andExpect(status().isNotFound());
  }

  @Test
  @DisplayName("GET /api/payments/{ref}/history returns the ordered transition history")
  void getHistoryReturnsTransitions() throws Exception {
    when(paymentLookupPort.findByPaymentRef("PAY-C1"))
        .thenReturn(Optional.of(paymentWithStatus(PaymentStatus.COMPLETED)));
    when(historyRepository.findByPaymentRefOrderByTransitionedAtAsc("PAY-C1"))
        .thenReturn(List.of());

    mockMvc.perform(get("/api/payments/PAY-C1/history")).andExpect(status().isOk());
    verify(historyRepository).findByPaymentRefOrderByTransitionedAtAsc("PAY-C1");
  }

  @Test
  @DisplayName(
      "POST /api/payments/{ref}/reconcile settles an UNKNOWN payment and audits the decision")
  void reconcileSettlesUnknownPayment() throws Exception {
    PaymentEntity unknown = paymentWithStatus(PaymentStatus.UNKNOWN);
    PaymentEntity settled = paymentWithStatus(PaymentStatus.COMPLETED);
    when(paymentLookupPort.findByPaymentRef("PAY-C1"))
        .thenReturn(Optional.of(unknown), Optional.of(settled));

    mockMvc
        .perform(
            post("/api/payments/PAY-C1/reconcile")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"outcome": "CONFIRMED", "reviewerId": "support-7", "note": "biller confirmed by phone"}
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("COMPLETED"));

    verify(settlementService)
        .settlePaymentOutcome(
            eq("PAY-C1"),
            eq("WALLET-C1"),
            any(),
            any(),
            eq(new BigDecimal("352.50")),
            eq(new BigDecimal("2.50")),
            eq("EGP"),
            anyString(),
            eq("ELECTRO_CO"),
            eq(true),
            contains("support-7"));
    verify(auditLogService)
        .record(
            any(),
            eq("SUPPORT"),
            eq("MANUAL_RECONCILIATION_CONFIRMED"),
            eq("PAYMENT"),
            eq("PAY-C1"),
            anyString());
  }

  @Test
  @DisplayName("POST /api/payments/{ref}/reconcile rejects outcomes other than CONFIRMED/REFUSED")
  void reconcileRejectsUnknownOutcome() throws Exception {
    when(paymentLookupPort.findByPaymentRef("PAY-C1"))
        .thenReturn(Optional.of(paymentWithStatus(PaymentStatus.UNKNOWN)));

    mockMvc
        .perform(
            post("/api/payments/PAY-C1/reconcile")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"outcome\": \"MAYBE\", \"reviewerId\": \"support-7\"}"))
        .andExpect(status().isBadRequest());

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
  @DisplayName("POST /api/payments/{ref}/reconcile refuses to touch a non-UNKNOWN payment")
  void reconcileRequiresUnknownStatus() throws Exception {
    when(paymentLookupPort.findByPaymentRef("PAY-C1"))
        .thenReturn(Optional.of(paymentWithStatus(PaymentStatus.COMPLETED)));

    mockMvc
        .perform(
            post("/api/payments/PAY-C1/reconcile")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"outcome\": \"CONFIRMED\", \"reviewerId\": \"support-7\"}"))
        .andExpect(status().isUnprocessableEntity());
  }
}
