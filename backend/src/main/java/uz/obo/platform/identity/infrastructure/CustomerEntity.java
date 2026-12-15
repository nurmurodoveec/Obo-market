package uz.obo.platform.identity.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

/** The part of a customer profile that sign-in needs. */
@Entity
@Table(name = "customers")
class CustomerEntity {

  @Id private UUID id;

  @Column(name = "user_id", nullable = false)
  private UUID userId;

  @Column(name = "display_name", nullable = false)
  private String displayName;

  @Column(name = "wholesale_approved", nullable = false)
  private boolean wholesaleApproved;

  protected CustomerEntity() {}

  UUID id() {
    return id;
  }

  String displayName() {
    return displayName;
  }

  boolean wholesaleApproved() {
    return wholesaleApproved;
  }
}
