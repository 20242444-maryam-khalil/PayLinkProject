package paylink.fraud.chain;

import paylink.fraud.FraudCheckRequest;
import paylink.fraud.FraudCheckResult;

import java.util.List;
import java.util.Objects;

public class FraudCheckChain {

    private final List<FraudCheckHandler> handlers;

    public FraudCheckChain(List<FraudCheckHandler> handlers) {
        Objects.requireNonNull(handlers, "handlers must not be null");
        this.handlers = List.copyOf(handlers);
    }

    public FraudCheckResult evaluate(FraudCheckRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        return executeAt(0, request);
    }

    private FraudCheckResult executeAt(int index, FraudCheckRequest request) {
        if (index >= handlers.size()) {
            return FraudCheckResult.allow();
        }
        FraudCheckHandler current = handlers.get(index);
        return current.handle(request, nextReq -> executeAt(index + 1, nextReq));
    }
}