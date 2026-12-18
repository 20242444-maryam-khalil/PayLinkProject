package paylink.integrations.webhook;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import paylink.payments.PaymentLookupPort;
import paylink.payments.PaymentNotFoundException;
import paylink.payments.entity.PaymentEntity;
import paylink.payments.service.PaymentSettlementService;

/**
 * Handles TopUpNet's asynchronous result (FR-14, hard case 6). The callback is first recorded in
 * callback_logs, which has a unique key per (biller, event id), so a duplicate callback is detected
 * even after a restart. Recording and settlement share one transaction.
 */
@Service
public class TopUpNetCallbackService {

  public static final String BILLER_CODE = "TOPUP_NET";
  private static final Logger log = LoggerFactory.getLogger(TopUpNetCallbackService.class);

  public enum Result {
    SETTLED,
    DUPLICATE_IGNORED
  }

  private final JdbcTemplate jdbcTemplate;
  private final PaymentLookupPort paymentLookupPort;
  private final PaymentSettlementService settlementService;

  public TopUpNetCallbackService(
      JdbcTemplate jdbcTemplate,
      PaymentLookupPort paymentLookupPort,
      PaymentSettlementService settlementService) {
    this.jdbcTemplate = jdbcTemplate;
    this.paymentLookupPort = paymentLookupPort;
    this.settlementService = settlementService;
  }

  @Transactional
  public Result handle(String eventId, String paymentRef, String status) {
    String effectiveEventId =
        eventId != null && !eventId.isBlank() ? eventId : paymentRef + ":" + status;

    int inserted =
        jdbcTemplate.update(
            "INSERT INTO callback_logs (id, biller_code, callback_event_id, payment_ref, status,"
                + " payload) VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (biller_code,"
                + " callback_event_id) DO NOTHING",
            UUID.randomUUID(),
            BILLER_CODE,
            effectiveEventId,
            paymentRef,
            status,
            "status=" + status);
    if (inserted == 0) {
      log.info(
          "DUPLICATE_CALLBACK_IGNORED biller={} eventId={} paymentRef={}",
          BILLER_CODE,
          effectiveEventId,
          paymentRef);
      return Result.DUPLICATE_IGNORED;
    }

    PaymentEntity payment =
        paymentLookupPort
            .findByPaymentRef(paymentRef)
            .orElseThrow(() -> new PaymentNotFoundException(paymentRef));
    boolean confirmed = "SUCCESS".equalsIgnoreCase(status) || "CONFIRMED".equalsIgnoreCase(status);

    settlementService.settlePaymentOutcome(
        payment.getPaymentRef(),
        payment.getWalletCode(),
        payment.getAgentId(),
        payment.getAgentWalletCode(),
        payment.getTotalAmount(),
        payment.getFeeAmount(),
        payment.getCurrency(),
        payment.getIdempotencyKey(),
        BILLER_CODE,
        confirmed,
        "TopUpNet callback " + effectiveEventId + " status " + status);
    return Result.SETTLED;
  }
}
