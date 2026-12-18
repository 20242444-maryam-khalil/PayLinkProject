package paylink.integrations.factory;

import java.util.Optional;
import java.util.concurrent.TimeoutException;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;
import paylink.integrations.adapter.BillerAdapter;
import paylink.payments.service.PaymentService.BillerOutcome;
import paylink.payments.service.PaymentService.BillerPaymentRequest;
import paylink.payments.service.PaymentService.BillerPaymentResponse;
import paylink.payments.service.PaymentService.BillerPort;

/**
 * The BillerPort used by PaymentService: it only routes to the adapter chosen by the factory, so
 * the payment module never knows a biller's protocol. An unknown biller is refused outright (no
 * money moves) instead of being silently confirmed.
 */
@Primary
@Component
public class RoutingBillerPortAdapter implements BillerPort {

  private final BillerAdapterFactory adapterFactory;

  public RoutingBillerPortAdapter(BillerAdapterFactory adapterFactory) {
    this.adapterFactory = adapterFactory;
  }

  @Override
  public BillerPaymentResponse submitPayment(BillerPaymentRequest request) throws TimeoutException {
    Optional<BillerAdapter> adapter = adapterFactory.findAdapter(request.billerCode());
    if (adapter.isEmpty()) {
      return unsupported(request.billerCode());
    }
    return adapter.get().submitPayment(request);
  }

  @Override
  public BillerPaymentResponse queryPaymentStatus(String paymentRef, String billerCode)
      throws TimeoutException {
    Optional<BillerAdapter> adapter = adapterFactory.findAdapter(billerCode);
    if (adapter.isEmpty()) {
      // Cannot ask anybody: stay unknown, never refund on a guess.
      return new BillerPaymentResponse(
          BillerOutcome.TIMEOUT, "No adapter registered for biller " + billerCode);
    }
    return adapter.get().queryPaymentStatus(paymentRef, billerCode);
  }

  private static BillerPaymentResponse unsupported(String billerCode) {
    return new BillerPaymentResponse(
        BillerOutcome.REFUSED, "Unsupported biller code: " + billerCode);
  }
}
