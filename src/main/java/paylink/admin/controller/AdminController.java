package paylink.admin.controller;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import paylink.admin.entity.AdminAuditLogEntity;
import paylink.admin.repository.AdminAuditLogRepository;
import paylink.admin.service.AdminStatsService;
import paylink.admin.service.AuditLogService;

@RestController
@RequestMapping("/api/admin")
public class AdminController {

    public record ConfigUpdateRequest(String key, String value, String actorRole) {
    }

    private final AdminStatsService adminStatsService;
    private final AuditLogService auditLogService;
    private final AdminAuditLogRepository auditLogRepository;

    public AdminController(
            AdminStatsService adminStatsService,
            AuditLogService auditLogService,
            AdminAuditLogRepository auditLogRepository) {
        this.adminStatsService = adminStatsService;
        this.auditLogService = auditLogService;
        this.auditLogRepository = auditLogRepository;
    }

    @GetMapping("/stats/daily")
    public ResponseEntity<AdminStatsService.DailyStatsSummary> dailyStats(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ResponseEntity.ok(adminStatsService.getDailyStats(date));
    }

    @GetMapping("/audit-logs")
    public ResponseEntity<List<AdminAuditLogEntity>> recentAuditLogs() {
        return ResponseEntity.ok(auditLogRepository.findTop50ByOrderByCreatedAtDesc());
    }

    @GetMapping("/config")
    public ResponseEntity getConfig() {
        return ResponseEntity.ok(adminStatsService.getRuntimeConfig());
    }

    @PutMapping("/config")
    public ResponseEntity updateConfig(@RequestBody ConfigUpdateRequest request) {
        String updatedValue = adminStatsService.updateRuntimeConfig(request.key(), request.value());
        String role = (request.actorRole() == null || request.actorRole().isBlank()) ? "ADMIN" : request.actorRole();
        auditLogService.record(
                null,
                role,
                "UPDATE_RUNTIME_CONFIG",
                "RUNTIME_CONFIG",
                request.key(),
                "Set " + request.key() + " = " + updatedValue);
        return ResponseEntity.ok(adminStatsService.getRuntimeConfig());
    }
}