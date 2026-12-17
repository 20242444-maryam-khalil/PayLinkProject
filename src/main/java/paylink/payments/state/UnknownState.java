package paylink.payments.state;

public final class UnknownState implements PaymentState {

    @Override
    public PaymentStatus status() {
        return PaymentStatus.UNKNOWN;
    }

    @Override
    public void markCompleted(PaymentContext context, String reason) {
        context.transitionTo(PaymentStatus.COMPLETED, reason);
    }

    @Override
    public void markFailed(PaymentContext context, String reason) {
        context.transitionTo(PaymentStatus.FAILED, reason);
    }
}