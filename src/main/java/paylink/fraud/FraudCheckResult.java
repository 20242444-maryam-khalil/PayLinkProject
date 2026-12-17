package paylink.fraud;

import java.util.Objects;

public record FraudCheckResult(
    boolean approved,
    String reasonCode,
    String reasonMessage,
    boolean triggerTemporaryBlock
) {
    public FraudCheckResult {
        Objects.requireNonNull(reasonCode, "reasonCode must not be null");
        Objects.requireNonNull(reasonMessage, "reasonMessage must not be null");
    }

    public static FraudCheckResult allow() {
        return new FraudCheckResult(true, "APPROVED", "All fraud checks passed", false);
    }

    public static FraudCheckResult rejected(String reasonCode, String reasonMessage) {
        return new FraudCheckResult(false, reasonCode, reasonMessage, false);
    }

    public static FraudCheckResult rejectedWithTemporaryBlock(String reasonCode, String reasonMessage) {
        return new FraudCheckResult(false, reasonCode, reasonMessage, true);
    }
}