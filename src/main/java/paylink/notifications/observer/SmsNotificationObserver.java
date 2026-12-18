package paylink.notifications.observer;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;
import paylink.payments.event.PaymentCompletedEvent;
import paylink.payments.event.PaymentFailedEvent;

@Component
public class SmsNotificationObserver implements NotificationChannelObserver {
  public record DeliveryRecord(String paymentRef, String status, int attempts) {}

  private volatile boolean providerDown = false;
  private final Map<String, DeliveryRecord> records = new ConcurrentHashMap<>();

  public void setProviderDown(boolean providerDown) {
    this.providerDown = providerDown;
  }

  public DeliveryRecord getRecord(String paymentRef) {
    return records.get(paymentRef);
  }

  @Override
  public String channel() {
    return "SMS";
  }

  @Override
  public void onPaymentCompleted(PaymentCompletedEvent event) {
    deliverWithRetry(
        event.paymentRef(), "COMPLETED " + event.totalAmount() + " " + event.currency());
  }

  @Override
  public void onPaymentFailed(PaymentFailedEvent event) {
    deliverWithRetry(event.paymentRef(), "FAILED " + event.reason());
  }

  private void deliverWithRetry(String paymentRef, String message) {
    int attempts = 0;
    while (attempts < 3) {
      attempts++;
      if (!providerDown) {
        records.put(paymentRef, new DeliveryRecord(paymentRef, "SENT", attempts));
        return;
      }
    }
    records.put(paymentRef, new DeliveryRecord(paymentRef, "UNDELIVERED", attempts));
  }
}
