package paylink.payments.state;

public final class FundsHeldState implements PaymentState {

    @Override
    public PaymentStatus status() {
        return PaymentStatus.FUNDS_HELD;
    }

    @Override
    public void markSentToBiller(PaymentContext context, String reason) {
        context.transitionTo(PaymentStatus.SENT_TO_BILLER, reason);
    }
}