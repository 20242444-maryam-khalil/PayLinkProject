package paylink.payments.state;

public final class SentToBillerState implements PaymentState {

    @Override
    public PaymentStatus status() {
        return PaymentStatus.SENT_TO_BILLER;
    }

    @Override
    public void markCompleted(PaymentContext context, String reason) {
        context.transitionTo(PaymentStatus.COMPLETED, reason);
    }

    @Override
    public void markFailed(PaymentContext context, String reason) {
        context.transitionTo(PaymentStatus.FAILED, reason);
    }

    @Override
    public void markUnknown(PaymentContext context, String reason) {
        context.transitionTo(PaymentStatus.UNKNOWN, reason);
    }
}