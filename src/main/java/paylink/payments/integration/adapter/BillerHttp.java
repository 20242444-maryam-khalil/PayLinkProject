package paylink.integrations.adapter;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.concurrent.TimeoutException;

/** Small shared HTTP helper. Any "no usable answer" situation is reported as a timeout. */
final class BillerHttp {

  private static final HttpClient CLIENT =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

  static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(10);

  record Reply(int status, String body) {}

  private BillerHttp() {}

  static Duration timeoutOrDefault(Duration requested) {
    return requested != null ? requested : DEFAULT_TIMEOUT;
  }

  /**
   * An unreachable or silent biller is reported as TimeoutException so the payment becomes UNKNOWN
   * and the money stays held (never auto-refunded when PayLink cannot be sure).
   */
  static Reply send(HttpRequest request) throws TimeoutException {
    try {
      HttpResponse<String> response = CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
      return new Reply(response.statusCode(), response.body() == null ? "" : response.body());
    } catch (HttpTimeoutException ex) {
      throw new TimeoutException("Biller did not answer in time: " + ex.getMessage());
    } catch (IOException ex) {
      throw new TimeoutException("Biller unreachable: " + ex.getMessage());
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new TimeoutException("Biller call interrupted");
    }
  }
}
