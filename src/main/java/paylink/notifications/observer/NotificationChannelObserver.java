package paylink.notifications.observer;

import paylink.payments.event.PaymentCompletedEvent;
import paylink.payments.event.PaymentFailedEvent;

public interface NotificationChannelObserver {
  String channel();

  void onPaymentCompleted(PaymentCompletedEvent event);

  void onPaymentFailed(PaymentFailedEvent event);
}
