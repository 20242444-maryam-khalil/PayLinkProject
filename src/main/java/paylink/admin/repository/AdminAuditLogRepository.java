package paylink.admin.repository;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import paylink.admin.entity.AdminAuditLogEntity;

public interface AdminAuditLogRepository extends JpaRepository<AdminAuditLogEntity, Long> {
    List<AdminAuditLogEntity> findTop50ByOrderByCreatedAtDesc();
}