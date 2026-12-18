package paylink.integrations.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import paylink.payments.service.PaymentService.BillerOutcome;
import paylink.payments.service.PaymentService.BillerPaymentRequest;
import paylink.payments.service.PaymentService.BillerPaymentResponse;

/**
 * TopUpNet (REST/JSON, asynchronous). The first answer is only "accepted"; the final result arrives
 * later on PayLink's webhook (see TopUpNetCallbackController).
 */
@Component
public class TopUpNetAsyncAdapter implements BillerAdapter {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final String baseUrl;
  private final String callbackUrl;

  public TopUpNetAsyncAdapter(
      @Value("${paylink.billers.topupnet.base-url:http://localhost:8083}") String baseUrl,
      @Value(
              "${paylink.billers.topupnet.callback-url:http://localhost:8080/api/webhooks/topupnet/callback}")
          String callbackUrl) {
    this.baseUrl = baseUrl;
    this.callbackUrl = callbackUrl;
  }

  @Override
  public String billerCode() {
    return "TOPUP_NET";
  }

  @Override
  public BillerPaymentResponse submitPayment(BillerPaymentRequest request) throws TimeoutException {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("payment_reference", request.paymentRef());
    payload.put("phone_number", request.billerAccountRef());
    payload.put("amount", request.amount().toPlainString());
    payload.put("callback_url", callbackUrl);
    String body;
    try {
      body = MAPPER.writeValueAsString(payload);
    } catch (Exception ex) {
      throw new IllegalStateException("Cannot serialise TopUpNet payload", ex);
    }
    HttpRequest http =
        HttpRequest.newBuilder(URI.create(baseUrl + "/topups"))
            .timeout(BillerHttp.timeoutOrDefault(request.timeout()))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build();
    BillerHttp.Reply reply = BillerHttp.send(http);
    if (reply.status() == 202 || reply.status() == 200) {
      return new BillerPaymentResponse(
          BillerOutcome.ACCEPTED, "TopUpNet accepted, waiting for callback");
    }
    if (reply.status() >= 500) {
      return new BillerPaymentResponse(
          BillerOutcome.TIMEOUT, "TopUpNet server error HTTP " + reply.status());
    }
    return new BillerPaymentResponse(
        BillerOutcome.REFUSED, "TopUpNet rejected request HTTP " + reply.status());
  }

  @Override
  public BillerPaymentResponse queryPaymentStatus(String paymentRef, String billerCode)
      throws TimeoutException {
    HttpRequest http =
        HttpRequest.newBuilder(URI.create(baseUrl + "/topups/" + paymentRef))
            .timeout(BillerHttp.DEFAULT_TIMEOUT)
            .GET()
            .build();
    BillerHttp.Reply reply = BillerHttp.send(http);
    try {
      JsonNode json = MAPPER.readTree(reply.body());
      String status = json.path("status").asText("");
      if ("SUCCESS".equalsIgnoreCase(status)) {
        return new BillerPaymentResponse(BillerOutcome.CONFIRMED, "TopUpNet reports success");
      }
      if ("FAILED".equalsIgnoreCase(status)) {
        return new BillerPaymentResponse(BillerOutcome.REFUSED, "TopUpNet reports failure");
      }
    } catch (Exception ex) {
      // fall through
    }
    return new BillerPaymentResponse(BillerOutcome.ACCEPTED, "TopUpNet still pending");
  }
}
