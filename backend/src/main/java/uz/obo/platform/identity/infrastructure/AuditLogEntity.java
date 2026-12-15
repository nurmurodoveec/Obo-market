package uz.obo.platform.identity.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import uz.obo.platform.identity.domain.Role;

/** One line of the append-only audit log, as written by sign-in and sign-out. */
@Entity
@Table(name = "audit_log")
class AuditLogEntity {

  @Id private UUID id;

  @Column(name = "actor_id")
  private UUID actorId;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.NAMED_ENUM)
  @Column(name = "actor_role", columnDefinition = "\"UserRole\"")
  private Role actorRole;

  @Column(nullable = false)
  private String action;

  @Column(name = "entity_type", nullable = false)
  private String entityType;

  @Column(name = "entity_id", nullable = false)
  private String entityId;

  /** The state after the action, as a JSON object. */
  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "after")
  private String after;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  protected AuditLogEntity() {}

  /** An action a user performed on their own account. */
  static AuditLogEntity ofUser(UserEntity user, String action, String afterJson, Instant now) {
    AuditLogEntity entry = new AuditLogEntity();
    entry.id = UUID.randomUUID();
    entry.actorId = user.id();
    entry.actorRole = user.role();
    entry.action = action;
    entry.entityType = "USER";
    entry.entityId = user.id().toString();
    entry.after = afterJson;
    entry.createdAt = now;
    return entry;
  }
}
