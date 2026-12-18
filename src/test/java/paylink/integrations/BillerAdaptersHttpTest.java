package paylink.integrations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import paylink.integrations.adapter.AquaCoSoapAdapter;
import paylink.integrations.adapter.BillerAdapter;
import paylink.integrations.adapter.ElectroCoV2Adapter;
import paylink.integrations.adapter.TopUpNetAsyncAdapter;
import paylink.integrations.factory.BillerAdapterFactory;
import paylink.integrations.factory.RoutingBillerPortAdapter;
import paylink.payments.service.PaymentService.BillerOutcome;
import paylink.payments.service.PaymentService.BillerPaymentRequest;
import paylink.payments.service.PaymentService.BillerPaymentResponse;

/** Biller adapters talk real HTTP to a tiny in-process server (no Docker needed). */
class BillerAdaptersHttpTest {

  private HttpServer server;
  private final AtomicReference<String> lastBody = new AtomicReference<>();
  private final AtomicReference<String> lastTimestamp = new AtomicReference<>();
  private final AtomicReference<String> lastSignature = new AtomicReference<>();

  @AfterEach
  void stopServer() {
    if (server != null) {
      server.stop(0);
    }
  }

  private String start(int status, String contentType, String responseBody) throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          lastBody.set(
              new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
          lastTimestamp.set(exchange.getRequestHeaders().getFirst("X-PayLink-Timestamp"));
          lastSignature.set(exchange.getRequestHeaders().getFirst("X-PayLink-Signature"));
          byte[] out = responseBody.getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", contentType);
          exchange.sendResponseHeaders(status, out.length);
          try (OutputStream os = exchange.getResponseBody()) {
            os.write(out);
          }
        });
    server.start();
    return "http://127.0.0.1:" + server.getAddress().getPort();
  }

  private static BillerPaymentRequest request(String billerCode, String account) {
    return new BillerPaymentRequest(
        "PAY-1", billerCode, account, new BigDecimal("350.00"), "EGP", Duration.ofSeconds(5));
  }

  @Test
  @DisplayName("ElectroCo v2: amount sent in piasters, request signed, PAID -> CONFIRMED")
  void electroCoV2SendsSignedPiasterRequest() throws Exception {
    String url = start(200, "application/json", "{\"status\":\"PAID\",\"transaction_id\":\"T1\"}");
    ElectroCoV2Adapter adapter = new ElectroCoV2Adapter(url, "secret");

    BillerPaymentResponse response = adapter.submitPayment(request("ELECTRO_CO", "12345678"));

    assertEquals(BillerOutcome.CONFIRMED, response.outcome());
    assertTrue(lastBody.get().contains("\"amount_piasters\":35000"));
    assertTrue(lastBody.get().contains("\"meter_number\":\"12345678\""));
    assertEquals(
        adapter.signPayload(lastTimestamp.get() + "." + lastBody.get()), lastSignature.get());
  }

  @Test
  @DisplayName("ElectroCo v2: REJECTED -> REFUSED; amounts below one piaster are not silently cut")
  void electroCoRejectedAndPiasterPrecision() throws Exception {
    String url = start(200, "application/json", "{\"status\":\"REJECTED\",\"reason\":\"X\"}");
    ElectroCoV2Adapter adapter = new ElectroCoV2Adapter(url, "secret");

    assertEquals(
        BillerOutcome.REFUSED, adapter.submitPayment(request("ELECTRO_CO", "1")).outcome());
    assertThrows(ArithmeticException.class, () -> adapter.toPiasters(new BigDecimal("1.005")));
  }

  @Test
  @DisplayName("An unreachable biller is reported as a timeout so the payment becomes UNKNOWN")
  void unreachableBillerIsATimeout() {
    ElectroCoV2Adapter adapter = new ElectroCoV2Adapter("http://127.0.0.1:1", "secret");
    assertThrows(TimeoutException.class, () -> adapter.submitPayment(request("ELECTRO_CO", "1")));
  }

  @Test
  @DisplayName("Hard case 3: AquaCo SOAP fault with an error code -> REFUSED with the code")
  void aquaCoSoapFaultIsRefused() throws Exception {
    String fault =
        "<soap:Envelope><soap:Body><soap:Fault><faultcode>E102</faultcode>"
            + "<faultstring>Amount exceeds the bill amount</faultstring></soap:Fault>"
            + "</soap:Body></soap:Envelope>";
    String url = start(500, "text/xml", fault);
    AquaCoSoapAdapter adapter = new AquaCoSoapAdapter(url);

    BillerPaymentResponse response = adapter.submitPayment(request("AQUA_CO", "WATER-001"));

    assertEquals(BillerOutcome.REFUSED, response.outcome());
    assertTrue(response.message().contains("E102"));
    assertTrue(lastBody.get().contains("<AccountNumber>WATER-001</AccountNumber>"));
  }

  @Test
  @DisplayName("AquaCo: PAID -> CONFIRMED")
  void aquaCoPaid() throws Exception {
    String url =
        start(
            200,
            "text/xml",
            "<soap:Envelope><soap:Body><PayBillResponse><Status>PAID</Status>"
                + "</PayBillResponse></soap:Body></soap:Envelope>");
    assertEquals(
        BillerOutcome.CONFIRMED,
        new AquaCoSoapAdapter(url).submitPayment(request("AQUA_CO", "A1")).outcome());
  }

  @Test
  @DisplayName("TopUpNet: the first answer is only ACCEPTED (final result comes by callback)")
  void topUpNetIsAsynchronous() throws Exception {
    String url = start(202, "application/json", "{\"status\":\"ACCEPTED\"}");
    TopUpNetAsyncAdapter adapter =
        new TopUpNetAsyncAdapter(url, "http://paylink/api/webhooks/topupnet/callback");

    assertEquals(
        BillerOutcome.ACCEPTED,
        adapter.submitPayment(request("TOPUP_NET", "01012345678")).outcome());
    assertTrue(lastBody.get().contains("/api/webhooks/topupnet/callback"));
  }

  @Test
  @DisplayName("Hard case 8: a new biller needs only a new adapter; unknown billers are refused")
  void newBillerNeedsOnlyANewAdapter() throws Exception {
    BillerAdapter newBiller =
        new BillerAdapter() {
          @Override
          public String billerCode() {
            return "NEW_CO";
          }

          @Override
          public BillerPaymentResponse submitPayment(BillerPaymentRequest request) {
            return new BillerPaymentResponse(BillerOutcome.CONFIRMED, "new biller ok");
          }

          @Override
          public BillerPaymentResponse queryPaymentStatus(String paymentRef, String billerCode) {
            return new BillerPaymentResponse(BillerOutcome.CONFIRMED, "new biller ok");
          }
        };
    RoutingBillerPortAdapter routing =
        new RoutingBillerPortAdapter(new BillerAdapterFactory(List.of(newBiller)));

    assertEquals(BillerOutcome.CONFIRMED, routing.submitPayment(request("NEW_CO", "1")).outcome());
    assertEquals(
        BillerOutcome.REFUSED, routing.submitPayment(request("NOT_REGISTERED", "1")).outcome());
    assertEquals(
        BillerOutcome.TIMEOUT, routing.queryPaymentStatus("PAY-1", "NOT_REGISTERED").outcome());
  }
}
