package paylink.payments.state;

public enum PaymentStatus {
    INITIATED(false),
    FUNDS_HELD(false),
    SENT_TO_BILLER(false),
    UNKNOWN(false),
    COMPLETED(true),
    FAILED(false),
    REJECTED(true),
    REFUNDED(true);

    private final boolean terminal;

    PaymentStatus(boolean terminal) {
        this.terminal = terminal;
    }

    public boolean isTerminal() {
        return terminal;
    }
}