package uz.obo.platform.identity.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** The part of a staff profile that sign-in needs. */
@Entity
@Table(name = "employees")
class EmployeeEntity {

  @Id private UUID id;

  @Column(name = "user_id", nullable = false)
  private UUID userId;

  @Column(name = "display_name", nullable = false)
  private String displayName;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  protected EmployeeEntity() {}

  EmployeeEntity(UUID userId, String displayName, Instant now) {
    this.id = UUID.randomUUID();
    this.userId = userId;
    this.displayName = displayName;
    this.createdAt = now;
  }

  UUID id() {
    return id;
  }

  String displayName() {
    return displayName;
  }
}
