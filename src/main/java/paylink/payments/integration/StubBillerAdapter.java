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
 * Default {@link BillerPort}: a deterministic in-process stub.
 *
 * <p>This used to be {@code @Profile("stub")}, so with no profile active there was no BillerPort
 * bean at all and the application context (and every {@code @SpringBootTest}) failed to start with
 * NoSuchBeanDefinitionException. It is now always registered. When a real routing adapter is added
 * and marked {@code @Primary}, that bean takes precedence and this stub simply stays unused.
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
