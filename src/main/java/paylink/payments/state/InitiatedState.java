package paylink.payments.state;

public final class InitiatedState implements PaymentState {

    @Override
    public PaymentStatus status() {
        return PaymentStatus.INITIATED;
    }

    @Override
    public void holdFunds(PaymentContext context, String reason) {
        context.transitionTo(PaymentStatus.FUNDS_HELD, reason);
    }

    @Override
    public void reject(PaymentContext context, String reason) {
        context.transitionTo(PaymentStatus.REJECTED, reason);
    }
}