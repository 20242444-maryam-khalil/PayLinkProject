package paylink.integrations.adapter;

import java.net.URI;
import java.net.http.HttpRequest;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import paylink.payments.service.PaymentService.BillerOutcome;
import paylink.payments.service.PaymentService.BillerPaymentRequest;
import paylink.payments.service.PaymentService.BillerPaymentResponse;

/** AquaCo (SOAP/XML over HTTP). SOAP faults carry the specific AquaCo error codes. */
@Component
public class AquaCoSoapAdapter implements BillerAdapter {

  private static final Pattern FAULT_CODE = Pattern.compile("<faultcode>(.*?)</faultcode>");
  private static final Pattern FAULT_TEXT = Pattern.compile("<faultstring>(.*?)</faultstring>");

  private final String baseUrl;

  public AquaCoSoapAdapter(
      @Value("${paylink.billers.aquaco.base-url:http://localhost:8082}") String baseUrl) {
    this.baseUrl = baseUrl;
  }

  @Override
  public String billerCode() {
    return "AQUA_CO";
  }

  @Override
  public BillerPaymentResponse submitPayment(BillerPaymentRequest request) throws TimeoutException {
    String body =
        envelope(
            "<PayBill><PaymentReference>"
                + xml(request.paymentRef())
                + "</PaymentReference><AccountNumber>"
                + xml(request.billerAccountRef())
                + "</AccountNumber><Amount>"
                + request.amount().toPlainString()
                + "</Amount></PayBill>");
    return interpret(post(body, BillerHttp.timeoutOrDefault(request.timeout())));
  }

  @Override
  public BillerPaymentResponse queryPaymentStatus(String paymentRef, String billerCode)
      throws TimeoutException {
    String body =
        envelope(
            "<GetPaymentStatus><PaymentReference>"
                + xml(paymentRef)
                + "</PaymentReference></GetPaymentStatus>");
    return interpret(post(body, BillerHttp.DEFAULT_TIMEOUT));
  }

  private BillerHttp.Reply post(String body, java.time.Duration timeout) throws TimeoutException {
    HttpRequest http =
        HttpRequest.newBuilder(URI.create(baseUrl + "/soap"))
            .timeout(timeout)
            .header("Content-Type", "text/xml; charset=utf-8")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build();
    return BillerHttp.send(http);
  }

  private BillerPaymentResponse interpret(BillerHttp.Reply reply) {
    String xml = reply.body();
    if (xml.contains("Fault>")) {
      return new BillerPaymentResponse(
          BillerOutcome.REFUSED,
          "AquaCo SOAP fault " + first(FAULT_CODE, xml) + ": " + first(FAULT_TEXT, xml));
    }
    if (xml.contains("<Status>PAID</Status>")) {
      return new BillerPaymentResponse(BillerOutcome.CONFIRMED, "AquaCo confirmed payment");
    }
    return new BillerPaymentResponse(
        BillerOutcome.TIMEOUT, "AquaCo gave no definite answer (HTTP " + reply.status() + ")");
  }

  private static String first(Pattern pattern, String text) {
    Matcher matcher = pattern.matcher(text);
    return matcher.find() ? matcher.group(1) : "";
  }

  private static String envelope(String inner) {
    return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
        + "<soap:Envelope xmlns:soap=\"http://schemas.xmlsoap.org/soap/envelope/\">"
        + "<soap:Body>"
        + inner
        + "</soap:Body></soap:Envelope>";
  }

  private static String xml(String value) {
    return value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;");
  }
}
