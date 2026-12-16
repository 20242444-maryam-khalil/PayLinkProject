package paylink.admin.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import paylink.admin.repository.AdminAuditLogRepository;
import paylink.admin.service.AdminStatsService;
import paylink.admin.service.AuditLogService;

@ExtendWith(MockitoExtension.class)
class AdminControllerTest {

    private MockMvc mockMvc;

    @Mock
    private AdminStatsService adminStatsService;

    @Mock
    private AuditLogService auditLogService;

    @Mock
    private AdminAuditLogRepository auditLogRepository;

    @BeforeEach
    void setUp() {
        AdminController controller = new AdminController(
                adminStatsService,
                auditLogService,
                auditLogRepository);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void getConfigReturnsRuntimeConfig() throws Exception {
        when(adminStatsService.getRuntimeConfig())
                .thenReturn(Map.of("DAILY_LIMIT_BASIC", "5000"));

        mockMvc.perform(get("/api/admin/config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.DAILY_LIMIT_BASIC").value("5000"));
    }

    @Test
    void getAuditLogsReturnsRecentEntries() throws Exception {
        when(auditLogRepository.findTop50ByOrderByCreatedAtDesc())
                .thenReturn(List.of());

        mockMvc.perform(get("/api/admin/audit-logs"))
                .andExpect(status().isOk());
    }

    @Test
    void putConfigUpdatesValueAndRecordsAuditLog() throws Exception {
        when(adminStatsService.updateRuntimeConfig("DAILY_LIMIT_BASIC", "6000"))
                .thenReturn("6000");
        when(adminStatsService.getRuntimeConfig())
                .thenReturn(Map.of("DAILY_LIMIT_BASIC", "6000"));

        String body = """
                {
                  "key": "DAILY_LIMIT_BASIC",
                  "value": "6000",
                  "actorRole": "ADMIN"
                }
                """;

        mockMvc.perform(put("/api/admin/config")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.DAILY_LIMIT_BASIC").value("6000"));

        verify(auditLogService).record(
                isNull(),
                eq("ADMIN"),
                eq("UPDATE_RUNTIME_CONFIG"),
                eq("RUNTIME_CONFIG"),
                eq("DAILY_LIMIT_BASIC"),
                any(String.class));
    }
}