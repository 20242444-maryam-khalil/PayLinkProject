package paylink.admin.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import paylink.accounts.entity.UserEntity;
import paylink.admin.entity.AdminAuditLogEntity;
import paylink.admin.repository.AdminAuditLogRepository;

@Service
public class AuditLogService {

    private final AdminAuditLogRepository auditLogRepository;

    public AuditLogService(AdminAuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    @Transactional
    public AdminAuditLogEntity record(
            UserEntity actor,
            String actorRole,
            String action,
            String targetEntity,
            String targetId,
            String details) {
        AdminAuditLogEntity log = new AdminAuditLogEntity();
        log.setActor(actor);
        log.setActorRole(actorRole);
        log.setAction(action);
        log.setTargetEntity(targetEntity);
        log.setTargetId(targetId);
        log.setDetails(details);
        return auditLogRepository.save(log);
    }
}