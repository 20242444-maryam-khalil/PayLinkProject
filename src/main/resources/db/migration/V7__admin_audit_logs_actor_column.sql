-- V7: fix the last schema/entity mismatch (found when `mvn verify` first ran the
-- Testcontainers integration tests with spring.jpa.hibernate.ddl-auto=validate).
--
-- AdminAuditLogEntity maps @JoinColumn(name = "actor_user_id") but V3 created the
-- column as actor_id, so Hibernate schema validation failed with:
--   Schema-validation: missing column [actor_user_id] in table [admin_audit_logs]
--
-- Renaming keeps the existing FK to users(id). Note: the entity declares
-- actor_role VARCHAR(32) / action VARCHAR(64) while V3 created VARCHAR(40)/VARCHAR(80);
-- the database being slightly more permissive is safe and Hibernate validation only
-- checks column existence, so those lengths are left unchanged.

ALTER TABLE admin_audit_logs RENAME COLUMN actor_id TO actor_user_id;
