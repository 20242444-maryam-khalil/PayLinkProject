package paylink.payments.state;

public final class RefundedState implements PaymentState {
    @Override
    public PaymentStatus status() {
        return PaymentStatus.REFUNDED;
    }
}