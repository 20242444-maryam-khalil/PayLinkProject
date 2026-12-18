package paylink.payments.integration;

import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import paylink.payments.service.PaymentService.BillerOutcome;
import paylink.payments.service.PaymentService.BillerPaymentRequest;
import paylink.payments.service.PaymentService.BillerPaymentResponse;
import paylink.payments.service.PaymentService.BillerPort;

/**
 * In-process stub biller so the payment flow is runnable end to end before Member 3's real biller
 * integration (integrations/adapter) lands. Delete or replace this class once the real
 * ElectroCo/AquaCo adapters are wired.
 *
 * <p>Behaviour is driven by the biller code so the 8 mandatory hard cases can be demoed without an
 * external system:
 *
 * <ul>
 *   <li>biller code contains {@code TIMEOUT} (e.g. {@code ELECTRO_CO_TIMEOUT}) — {@link
 *       #submitPayment} answers slower than the allowed timeout and therefore throws {@link
 *       TimeoutException}, moving the payment to UNKNOWN (hard case 2);
 *   <li>biller code contains {@code REFUSE} or equals {@code AQUA_CO} — returns REFUSED (hard case
 *       3, AquaCo rejects the payment);
 *   <li>anything else — returns CONFIRMED.
 * </ul>
 *
 * <p>{@link #queryPaymentStatus} (used by the 1m/5m/15m re-query job) confirms by default, and
 * keeps returning TIMEOUT for {@code *TIMEOUT*} billers so retries can also be exercised.
 */
@Component
public class StubBillerAdapter implements BillerPort {

  private final long responseDelayMillis;

  public StubBillerAdapter(
      @Value("${paylink.biller.stub.response-delay-millis:0}") long responseDelayMillis) {
    this.responseDelayMillis = Math.max(0, responseDelayMillis);
  }

  @Override
  public BillerPaymentResponse submitPayment(BillerPaymentRequest request) throws TimeoutException {
    Objects.requireNonNull(request, "request must not be null");
    String billerCode = normalize(request.billerCode());
    simulateLatency();

    if (billerCode.contains("TIMEOUT")) {
      // Simulates a biller slower than the allowed timeout (e.g. ElectroCo answering in 12s
      // against a 10s timeout) without actually sleeping 12 seconds in tests and demos.
      throw new TimeoutException(
          "Stub biller " + request.billerCode() + " did not answer within the allowed timeout");
    }
    if (billerCode.contains("REFUSE") || billerCode.equals("AQUA_CO")) {
      return new BillerPaymentResponse(
          BillerOutcome.REFUSED, "Stub biller " + request.billerCode() + " refused the payment");
    }
    return new BillerPaymentResponse(
        BillerOutcome.CONFIRMED,
        "Stub biller " + request.billerCode() + " confirmed payment " + request.paymentRef());
  }

  @Override
  public BillerPaymentResponse queryPaymentStatus(String paymentRef, String billerCode)
      throws TimeoutException {
    String code = normalize(billerCode);
    if (code.contains("TIMEOUT")) {
      return new BillerPaymentResponse(BillerOutcome.TIMEOUT, "Status still pending");
    }
    return new BillerPaymentResponse(
        BillerOutcome.CONFIRMED, "Stub biller " + billerCode + " confirmed on re-query");
  }

  private void simulateLatency() {
    if (responseDelayMillis <= 0) {
      return;
    }
    try {
      Thread.sleep(responseDelayMillis);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    }
  }

  private static String normalize(String billerCode) {
    return billerCode == null ? "" : billerCode.toUpperCase(Locale.ROOT);
  }
}
