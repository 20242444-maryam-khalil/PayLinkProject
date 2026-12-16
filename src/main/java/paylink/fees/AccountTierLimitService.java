package paylink.fees;

import java.math.BigDecimal;
import org.springframework.stereotype.Service;

@Service
public class AccountTierLimitService {

    public static final BigDecimal BASIC_DAILY_LIMIT = new BigDecimal("5000");
    public static final BigDecimal VERIFIED_DAILY_LIMIT = new BigDecimal("30000");

    public BigDecimal getDailyLimit(String tier) {
        if (tier != null && tier.trim().equalsIgnoreCase("VERIFIED")) {
            return VERIFIED_DAILY_LIMIT;
        }
        return BASIC_DAILY_LIMIT;
    }

    public void enforceDailyLimit(String tier, BigDecimal spentToday, BigDecimal amount) {
        BigDecimal safeSpent = spentToday == null ? BigDecimal.ZERO : spentToday;
        BigDecimal safeAmount = amount == null ? BigDecimal.ZERO : amount;
        BigDecimal limit = getDailyLimit(tier);

        if (safeSpent.add(safeAmount).compareTo(limit) > 0) {
            throw new IllegalArgumentException(
                    "Daily limit exceeded for tier " + (tier == null ? "BASIC" : tier.trim().toUpperCase()));
        }
    }
}