package paylink.fraud;

import java.math.BigDecimal;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "paylink.fraud")
public record FraudProperties(
    BigDecimal minSinglePayment,
    BigDecimal maxSinglePayment,
    BigDecimal dailyLimitBasic,
    BigDecimal dailyLimitVerified,
    int velocityMaxAttempts,
    Duration velocityWindow,
    Duration velocityBlockDuration) {

  public FraudThresholds toThresholds() {
    Duration blockDuration =
        velocityBlockDuration != null ? velocityBlockDuration : Duration.ofMinutes(10);
    Duration window = velocityWindow != null ? velocityWindow : Duration.ofSeconds(60);
    return new FraudThresholds(
        minSinglePayment,
        maxSinglePayment,
        dailyLimitBasic,
        dailyLimitVerified,
        velocityMaxAttempts,
        window,
        blockDuration);
  }
}
