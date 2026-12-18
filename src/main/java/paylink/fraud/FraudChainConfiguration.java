package paylink.fraud;

import java.util.List;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import paylink.fraud.chain.BillerActiveCheckHandler;
import paylink.fraud.chain.BlockedAccountCheckHandler;
import paylink.fraud.chain.DailyTierLimitCheckHandler;
import paylink.fraud.chain.FraudCheckChain;
import paylink.fraud.chain.SinglePaymentLimitCheckHandler;
import paylink.fraud.chain.VelocityCheckHandler;

@Configuration
@EnableConfigurationProperties(FraudProperties.class)
public class FraudChainConfiguration {

  @Bean
  public FraudThresholds fraudThresholds(FraudProperties properties) {
    return properties.toThresholds();
  }

  @Bean
  public FraudCheckChain fraudCheckChain(FraudThresholds thresholds) {
    return new FraudCheckChain(
        List.of(
            new BlockedAccountCheckHandler(),
            new BillerActiveCheckHandler(true),
            new SinglePaymentLimitCheckHandler(thresholds),
            new DailyTierLimitCheckHandler(thresholds),
            new VelocityCheckHandler(thresholds)));
  }
}
