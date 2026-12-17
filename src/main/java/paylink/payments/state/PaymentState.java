package paylink.payments.state;

public interface PaymentState {

    PaymentStatus status();

    default void holdFunds(PaymentContext context, String reason) {
        throw illegal(PaymentStatus.FUNDS_HELD, reason);
    }

    default void reject(PaymentContext context, String reason) {
        throw illegal(PaymentStatus.REJECTED, reason);
    }

    default void markSentToBiller(PaymentContext context, String reason) {
        throw illegal(PaymentStatus.SENT_TO_BILLER, reason);
    }

    default void markCompleted(PaymentContext context, String reason) {
        throw illegal(PaymentStatus.COMPLETED, reason);
    }

    default void markFailed(PaymentContext context, String reason) {
        throw illegal(PaymentStatus.FAILED, reason);
    }

    default void markUnknown(PaymentContext context, String reason) {
        throw illegal(PaymentStatus.UNKNOWN, reason);
    }

    default void markRefunded(PaymentContext context, String reason) {
        throw illegal(PaymentStatus.REFUNDED, reason);
    }

    default InvalidPaymentStateTransitionException illegal(PaymentStatus target, String reason) {
        String msg = String.format(
            "Illegal payment state transition from %s to %s (reason: %s)",
            status(), target, reason
        );
        return new InvalidPaymentStateTransitionException(status(), target, msg);
    }
}