package paylink.payments.state;

import java.util.EnumMap;
import java.util.Map;

public class PaymentStateRegistry {

    private final Map<PaymentStatus, PaymentState> states = new EnumMap<>(PaymentStatus.class);

    public PaymentStateRegistry() {
        register(new InitiatedState());
        register(new FundsHeldState());
        register(new SentToBillerState());
        register(new UnknownState());
        register(new CompletedState());
        register(new FailedState());
        register(new RejectedState());
        register(new RefundedState());
    }

    private void register(PaymentState state) {
        states.put(state.status(), state);
    }

    public PaymentState get(PaymentStatus status) {
        PaymentState state = states.get(status);
        if (state == null) {
            throw new IllegalArgumentException("No PaymentState registered for status: " + status);
        }
        return state;
    }
}