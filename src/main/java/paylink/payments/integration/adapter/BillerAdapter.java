package paylink.integrations.adapter;

import java.util.concurrent.TimeoutException;
import paylink.payments.service.PaymentService.BillerPaymentRequest;
import paylink.payments.service.PaymentService.BillerPaymentResponse;

/**
 * Adapter pattern: one implementation per biller hides the biller's protocol (JSON, SOAP/XML,
 * asynchronous callbacks) behind the same two operations. Adding a biller means adding one class
 * that implements this interface plus configuration (hard case 8).
 */
public interface BillerAdapter {

  /** Biller code this adapter serves, for example {@code ELECTRO_CO}. */
  String billerCode();

  BillerPaymentResponse submitPayment(BillerPaymentRequest request) throws TimeoutException;

  BillerPaymentResponse queryPaymentStatus(String paymentRef, String billerCode)
      throws TimeoutException;
}
