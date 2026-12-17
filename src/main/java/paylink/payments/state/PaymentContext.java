package paylink.payments.state;

import paylink.payments.entity.PaymentEntity;

import java.time.Instant;
import java.util.Objects;

public class PaymentContext {

    private final PaymentEntity payment;
    private final PaymentStateRegistry registry;
    private final PaymentStateHistoryAppender historyAppender;

    public PaymentContext(PaymentEntity payment,
                          PaymentStateRegistry registry,
                          PaymentStateHistoryAppender historyAppender) {
        this.payment = Objects.requireNonNull(payment, "payment must not be null");
        this.registry = Objects.requireNonNull(registry, "registry must not be null");
        this.historyAppender = Objects.requireNonNull(historyAppender, "historyAppender must not be null");
    }

    public PaymentState currentState() {
        return registry.get(payment.getStatus());
    }

    public PaymentStatus getStatus() {
        return payment.getStatus();
    }

    public void holdFunds(String reason) {
        currentState().holdFunds(this, reason);
    }

    public void reject(String reason) {
        currentState().reject(this, reason);
    }

    public void markSentToBiller(String reason) {
        currentState().markSentToBiller(this, reason);
    }

    public void markCompleted(String reason) {
        currentState().markCompleted(this, reason);
    }

    public void markFailed(String reason) {
        currentState().markFailed(this, reason);
    }

    public void markUnknown(String reason) {
        currentState().markUnknown(this, reason);
    }

    public void markRefunded(String reason) {
        currentState().markRefunded(this, reason);
    }

    void transitionTo(PaymentStatus nextStatus, String reason) {
        PaymentStatus previous = payment.getStatus();
        Instant now = Instant.now();
        payment.setStatus(nextStatus);
        payment.setUpdatedAt(now);
        historyAppender.append(payment, previous, nextStatus, reason, now);
    }
}