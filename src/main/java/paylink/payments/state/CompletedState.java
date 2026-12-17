package paylink.payments.state;

public final class CompletedState implements PaymentState {
    @Override
    public PaymentStatus status() {
        return PaymentStatus.COMPLETED;
    }
}