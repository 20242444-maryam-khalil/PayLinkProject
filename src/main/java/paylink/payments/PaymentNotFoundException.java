package paylink.payments;

public class PaymentNotFoundException extends RuntimeException {

    private final String paymentRef;

    public PaymentNotFoundException(String paymentRef) {
        super("Payment not found for reference: " + paymentRef);
        this.paymentRef = paymentRef;
    }

    public String getPaymentRef() {
        return paymentRef;
    }
}