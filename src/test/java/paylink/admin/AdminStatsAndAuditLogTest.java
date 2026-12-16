package paylink.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import paylink.admin.entity.AdminAuditLogEntity;
import paylink.admin.repository.AdminAuditLogRepository;
import paylink.admin.service.AdminStatsService;
import paylink.admin.service.AuditLogService;
import paylink.ledger.repository.TransactionRepository;

@ExtendWith(MockitoExtension.class)
class AdminStatsAndAuditLogTest {

    @Mock
    private TransactionRepository transactionRepository;

    @Mock
    private AdminAuditLogRepository auditLogRepository;

    @Test
    void dailyStatsAggregatesPostedVolumeAndFeesForDate() {
        LocalDate target = LocalDate.of(2026, 12, 16);
        OffsetDateTime start = target.atStartOfDay().atOffset(ZoneOffset.UTC);
        OffsetDateTime end = target.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC);

        when(transactionRepository.countByCreatedAtBetween(start, end)).thenReturn(3L);
        when(transactionRepository.sumPostedAmountBetween(start, end)).thenReturn(new BigDecimal("1250.0000"));
        when(transactionRepository.sumPostedFeesBetween(start, end)).thenReturn(new BigDecimal("15.0000"));

        AdminStatsService statsService = new AdminStatsService(transactionRepository);
        AdminStatsService.DailyStatsSummary summary = statsService.getDailyStats(target);

        assertEquals(3L, summary.totalTransactions());
        assertEquals(0, new BigDecimal("1250.0000").compareTo(summary.totalPostedAmount()));
        assertEquals(0, new BigDecimal("15.0000").compareTo(summary.totalPostedFees()));
    }

    @Test
    void auditLogServiceSavesImmutableAuditRecord() {
        when(auditLogRepository.save(any(AdminAuditLogEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        AuditLogService auditLogService = new AuditLogService(auditLogRepository);
        AdminAuditLogEntity saved = auditLogService.record(
                null, "ADMIN", "UPDATE_RUNTIME_CONFIG", "RUNTIME_CONFIG", "agent.commission.rate", "0.4000");

        assertEquals("ADMIN", saved.getActorRole());
        assertEquals("UPDATE_RUNTIME_CONFIG", saved.getAction());
        verify(auditLogRepository).save(any(AdminAuditLogEntity.class));
    }
}