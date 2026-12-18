package paylink.notifications.observer;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import paylink.payments.event.PaymentCompletedEvent;
import paylink.payments.event.PaymentFailedEvent;

@Component
public class PaymentEventObserver {

  private static final Logger log = LoggerFactory.getLogger(PaymentEventObserver.class);

  private final List<NotificationChannelObserver> observers;

  public PaymentEventObserver(List<NotificationChannelObserver> observers) {
    this.observers = observers;
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  public void onPaymentCompleted(PaymentCompletedEvent event) {
    if (event == null) {
      return;
    }
    for (NotificationChannelObserver observer : observers) {
      try {
        observer.onPaymentCompleted(event);
      } catch (Exception ex) {
        log.warn(
            "Observer {} failed onPaymentCompleted for paymentRef={}: {}",
            observer.channel(),
            event.paymentRef(),
            ex.getMessage());
      }
    }
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  public void onPaymentFailed(PaymentFailedEvent event) {
    if (event == null) {
      return;
    }
    for (NotificationChannelObserver observer : observers) {
      try {
        observer.onPaymentFailed(event);
      } catch (Exception ex) {
        log.warn(
            "Observer {} failed onPaymentFailed for paymentRef={}: {}",
            observer.channel(),
            event.paymentRef(),
            ex.getMessage());
      }
    }
  }
}
