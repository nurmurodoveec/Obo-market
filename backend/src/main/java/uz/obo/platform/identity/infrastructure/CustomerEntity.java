package uz.obo.platform.identity.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.DynamicUpdate;

/** The part of a customer profile that sign-in needs. */
@Entity
@Table(name = "customers")
@DynamicUpdate
class CustomerEntity {

  @Id private UUID id;

  @Column(name = "user_id", nullable = false)
  private UUID userId;

  @Column(name = "display_name", nullable = false)
  private String displayName;

  @Column(name = "wholesale_approved", nullable = false)
  private boolean wholesaleApproved;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  protected CustomerEntity() {}

  /** The profile of a customer who has just registered: retail prices until an admin decides. */
  CustomerEntity(UUID userId, String displayName, Instant now) {
    this.id = UUID.randomUUID();
    this.userId = userId;
    this.displayName = displayName;
    this.wholesaleApproved = false;
    this.createdAt = now;
  }

  /** A customer an administrator created by hand is trusted with wholesale prices at once. */
  static CustomerEntity createdByAdministrator(UUID userId, String displayName, Instant now) {
    CustomerEntity customer = new CustomerEntity(userId, displayName, now);
    customer.wholesaleApproved = true;
    return customer;
  }

  void approveWholesale(boolean approved) {
    wholesaleApproved = approved;
  }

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
