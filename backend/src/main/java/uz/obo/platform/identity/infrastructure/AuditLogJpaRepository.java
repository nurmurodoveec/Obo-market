package uz.obo.platform.identity.infrastructure;

import java.util.UUID;
import org.springframework.data.repository.Repository;

interface AuditLogJpaRepository extends Repository<AuditLogEntity, UUID> {

  AuditLogEntity save(AuditLogEntity entry);
}
