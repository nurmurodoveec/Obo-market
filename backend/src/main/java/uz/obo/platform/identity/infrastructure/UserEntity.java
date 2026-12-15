package uz.obo.platform.identity.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import uz.obo.platform.identity.domain.Role;

@Entity
@Table(name = "users")
@DynamicUpdate
class UserEntity {

  @Id private UUID id;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.NAMED_ENUM)
  @Column(nullable = false, columnDefinition = "\"UserRole\"")
  private Role role;

  private String login;

  private String phone;

  @Column(name = "password_hash")
  private String passwordHash;

  @Column(nullable = false)
  private boolean enabled;

  @Column(name = "must_change_password", nullable = false)
  private boolean mustChangePassword;

  @Column(name = "credential_version", nullable = false)
  private int credentialVersion;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected UserEntity() {}

  /** A customer who has just registered: enabled, with a password of their own choosing. */
  static UserEntity newCustomer(String phone, String passwordHash, Instant now) {
    return newAccount(Role.CUSTOMER, null, phone, passwordHash, false, now);
  }

  /**
   * An account an administrator creates for an employee ({@code login}) or a customer ({@code
   * phone}): enabled, with a temporary password its owner must replace.
   */
  static UserEntity createdByAdministrator(
      Role role, String login, String phone, String temporaryPasswordHash, Instant now) {
    return newAccount(role, login, phone, temporaryPasswordHash, true, now);
  }

  private static UserEntity newAccount(
      Role role,
      String login,
      String phone,
      String passwordHash,
      boolean mustChangePassword,
      Instant now) {
    UserEntity user = new UserEntity();
    user.id = UUID.randomUUID();
    user.role = role;
    user.login = login;
    user.phone = phone;
    user.passwordHash = passwordHash;
    user.enabled = true;
    user.mustChangePassword = mustChangePassword;
    user.credentialVersion = 1;
    user.createdAt = now;
    user.updatedAt = now;
    return user;
  }

  /**
   * The database requires every credential change to advance the version by exactly one, and ends
   * the account's sessions when it does.
   */
  void replacePassword(String newPasswordHash, Instant now) {
    passwordHash = newPasswordHash;
    mustChangePassword = false;
    credentialVersion += 1;
    updatedAt = now;
  }

  /** A password someone else chose: its owner must replace it at the next sign-in. */
  void replaceWithTemporaryPassword(String temporaryPasswordHash, Instant now) {
    replacePassword(temporaryPasswordHash, now);
    mustChangePassword = true;
  }

  /** Whether the account may sign in is part of its credentials: its sessions end either way. */
  void setEnabled(boolean value, Instant now) {
    enabled = value;
    credentialVersion += 1;
    updatedAt = now;
  }

  /**
   * Records that something about the account changed without touching its credentials. Anyone who
   * read the account before now and is still deciding on it must look again.
   */
  void touch(Instant now) {
    updatedAt = now;
  }

  UUID id() {
    return id;
  }

  Role role() {
    return role;
  }

  String login() {
    return login;
  }

  String phone() {
    return phone;
  }

  String passwordHash() {
    return passwordHash;
  }

  boolean enabled() {
    return enabled;
  }

  boolean mustChangePassword() {
    return mustChangePassword;
  }

  int credentialVersion() {
    return credentialVersion;
  }
}
