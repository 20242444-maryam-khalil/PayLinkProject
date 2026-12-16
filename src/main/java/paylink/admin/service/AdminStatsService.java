package paylink.admin.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import paylink.ledger.repository.TransactionRepository;

@Service
public class AdminStatsService {

    public record DailyStatsSummary(
            LocalDate date,
            long totalTransactions,
            BigDecimal totalPostedAmount,
            BigDecimal totalPostedFees) {
    }

    private final TransactionRepository transactionRepository;
    private final Map<String, String> runtimeConfig = new ConcurrentHashMap<>(Map.of(
            "daily.limit.basic.egp", "5000.0000",
            "daily.limit.verified.egp", "30000.0000",
            "agent.commission.rate", "0.4000"));

    public AdminStatsService(TransactionRepository transactionRepository) {
        this.transactionRepository = transactionRepository;
    }

    @Transactional(readOnly = true)
    public DailyStatsSummary getDailyStats(LocalDate date) {
        LocalDate targetDate = date != null ? date : LocalDate.now(ZoneOffset.UTC);
        OffsetDateTime start = targetDate.atStartOfDay().atOffset(ZoneOffset.UTC);
        OffsetDateTime end = targetDate.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC);

        long count = transactionRepository.countByCreatedAtBetween(start, end);
        BigDecimal volume = transactionRepository
                .sumPostedAmountBetween(start, end)
                .setScale(4, RoundingMode.HALF_UP);
        BigDecimal fees = transactionRepository
                .sumPostedFeesBetween(start, end)
                .setScale(4, RoundingMode.HALF_UP);

        return new DailyStatsSummary(targetDate, count, volume, fees);
    }

    public Map<String, String> getRuntimeConfig() {
        return Map.copyOf(runtimeConfig);
    }

    public String updateRuntimeConfig(String key, String value) {
        if (key == null || key.isBlank() || value == null) {
            throw new IllegalArgumentException("Config key and value are required");
        }
        runtimeConfig.put(key.trim(), value.trim());
        return runtimeConfig.get(key.trim());
    }
}