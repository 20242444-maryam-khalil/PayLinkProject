package paylink.payments.state;

public class InvalidPaymentStateTransitionException extends RuntimeException {

    private final PaymentStatus from;
    private final PaymentStatus to;

    public InvalidPaymentStateTransitionException(PaymentStatus from, PaymentStatus to, String message) {
        super(message);
        this.from = from;
        this.to = to;
    }

    public PaymentStatus getFrom() {
        return from;
    }

    public PaymentStatus getTo() {
        return to;
    }
}