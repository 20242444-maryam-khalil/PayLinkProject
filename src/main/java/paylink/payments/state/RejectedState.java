package paylink.payments.state;

public final class RejectedState implements PaymentState {
    @Override
    public PaymentStatus status() {
        return PaymentStatus.REJECTED;
    }
}