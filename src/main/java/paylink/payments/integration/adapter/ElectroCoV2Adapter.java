package paylink.integrations.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeoutException;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import paylink.payments.service.PaymentService.BillerOutcome;
import paylink.payments.service.PaymentService.BillerPaymentRequest;
import paylink.payments.service.PaymentService.BillerPaymentResponse;

/**
 * ElectroCo API v2 (REST/JSON). Everything that changed in v2 lives in this class: renamed JSON
 * fields, amounts in integer piasters instead of EGP, and an HMAC-SHA256 signature header.
 */
@Component
public class ElectroCoV2Adapter implements BillerAdapter {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final String baseUrl;
  private final String signingSecret;

  public ElectroCoV2Adapter(
      @Value("${paylink.billers.electroco.base-url:http://localhost:8081}") String baseUrl,
      @Value("${paylink.billers.electroco.signing-secret:paylink-electro-v2-dev-secret}")
          String signingSecret) {
    this.baseUrl = baseUrl;
    this.signingSecret = signingSecret;
  }

  @Override
  public String billerCode() {
    return "ELECTRO_CO";
  }

  /** EGP (BigDecimal) to integer piasters. Fails loudly if the amount has sub-piaster digits. */
  public long toPiasters(BigDecimal egpAmount) {
    return egpAmount.multiply(BigDecimal.valueOf(100)).longValueExact();
  }

  /** HMAC-SHA256, lowercase hex, over {@code timestamp + "." + body}. */
  public String signPayload(String canonical) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(signingSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      byte[] raw = mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8));
      StringBuilder hex = new StringBuilder(raw.length * 2);
      for (byte b : raw) {
        hex.append(String.format("%02x", b));
      }
      return hex.toString();
    } catch (Exception ex) {
      throw new IllegalStateException("Failed to sign ElectroCo v2 payload", ex);
    }
  }

  @Override
  public BillerPaymentResponse submitPayment(BillerPaymentRequest request) throws TimeoutException {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("payment_reference", request.paymentRef());
    payload.put("meter_number", request.billerAccountRef());
    payload.put("amount_piasters", toPiasters(request.amount()));
    payload.put("currency", request.currency());
    String body = toJson(payload);
    String timestamp = String.valueOf(Instant.now().getEpochSecond());

    HttpRequest http =
        HttpRequest.newBuilder(URI.create(baseUrl + "/v2/payments"))
            .timeout(BillerHttp.timeoutOrDefault(request.timeout()))
            .header("Content-Type", "application/json")
            .header("X-PayLink-Timestamp", timestamp)
            .header("X-PayLink-Signature", signPayload(timestamp + "." + body))
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build();
    return interpret(BillerHttp.send(http));
  }

  @Override
  public BillerPaymentResponse queryPaymentStatus(String paymentRef, String billerCode)
      throws TimeoutException {
    String timestamp = String.valueOf(Instant.now().getEpochSecond());
    HttpRequest http =
        HttpRequest.newBuilder(URI.create(baseUrl + "/v2/payments/" + paymentRef))
            .timeout(BillerHttp.DEFAULT_TIMEOUT)
            .header("X-PayLink-Timestamp", timestamp)
            .header("X-PayLink-Signature", signPayload(timestamp + "."))
            .GET()
            .build();
    return interpret(BillerHttp.send(http));
  }

  private BillerPaymentResponse interpret(BillerHttp.Reply reply) {
    if (reply.status() == 404) {
      // The biller has no record (yet). Not a definite refusal, so the payment stays unknown.
      return new BillerPaymentResponse(BillerOutcome.TIMEOUT, "ElectroCo has no record yet");
    }
    if (reply.status() >= 500) {
      return new BillerPaymentResponse(
          BillerOutcome.TIMEOUT, "ElectroCo server error HTTP " + reply.status());
    }
    if (reply.status() >= 400) {
      return new BillerPaymentResponse(
          BillerOutcome.REFUSED, "ElectroCo rejected request HTTP " + reply.status());
    }
    try {
      JsonNode json = MAPPER.readTree(reply.body());
      String status = json.path("status").asText("");
      if ("PAID".equalsIgnoreCase(status)) {
        return new BillerPaymentResponse(
            BillerOutcome.CONFIRMED,
            "ElectroCo v2 confirmed, transaction " + json.path("transaction_id").asText(""));
      }
      if ("REJECTED".equalsIgnoreCase(status)) {
        return new BillerPaymentResponse(
            BillerOutcome.REFUSED, "ElectroCo v2 rejected: " + json.path("reason").asText(""));
      }
    } catch (Exception ex) {
      // fall through: unreadable answer is treated as "no answer"
    }
    return new BillerPaymentResponse(BillerOutcome.TIMEOUT, "ElectroCo answer not understood");
  }

  private static String toJson(Map<String, Object> payload) {
    try {
      return MAPPER.writeValueAsString(payload);
    } catch (Exception ex) {
      throw new IllegalStateException("Cannot serialise ElectroCo payload", ex);
    }
  }
}
