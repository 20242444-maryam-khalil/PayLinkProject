package paylink.payments.state;

public final class FailedState implements PaymentState {

    @Override
    public PaymentStatus status() {
        return PaymentStatus.FAILED;
    }

    @Override
    public void markRefunded(PaymentContext context, String reason) {
        context.transitionTo(PaymentStatus.REFUNDED, reason);
    }
}