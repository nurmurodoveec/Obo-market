package uz.obo.platform.identity.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** The database refuses any change to a session except "seen later" and "revoked". */
@Entity
@Table(name = "auth_sessions")
@DynamicUpdate
class AuthSessionEntity {

  @Id private UUID id;

  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(name = "token_hash", nullable = false, length = 64, columnDefinition = "char(64)")
  private String tokenHash;

  @Column(name = "csrf_token", nullable = false)
  private String csrfToken;

  @Column(name = "user_id", nullable = false)
  private UUID userId;

  @Column(name = "credential_version", nullable = false)
  private int credentialVersion;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "last_seen_at", nullable = false)
  private Instant lastSeenAt;

  @Column(name = "expires_at", nullable = false)
  private Instant expiresAt;

  @Column(name = "revoked_at")
  private Instant revokedAt;

  protected AuthSessionEntity() {}

  AuthSessionEntity(
      String tokenHash,
      String csrfToken,
      UUID userId,
      int credentialVersion,
      Instant now,
      Instant expiresAt) {
    this.id = UUID.randomUUID();
    this.tokenHash = tokenHash;
    this.csrfToken = csrfToken;
    this.userId = userId;
    this.credentialVersion = credentialVersion;
    this.createdAt = now;
    this.lastSeenAt = now;
    this.expiresAt = expiresAt;
  }

  String tokenHash() {
    return tokenHash;
  }

  String csrfToken() {
    return csrfToken;
  }

  UUID userId() {
    return userId;
  }

  int credentialVersion() {
    return credentialVersion;
  }

  Instant createdAt() {
    return createdAt;
  }

  Instant lastSeenAt() {
    return lastSeenAt;
  }

  Instant expiresAt() {
    return expiresAt;
  }

  Instant revokedAt() {
    return revokedAt;
  }

  void seenAt(Instant now) {
    if (now.isAfter(lastSeenAt)) {
      lastSeenAt = now;
    }
  }

  /** {@code false} when it was revoked before. */
  boolean revoke(Instant now) {
    if (revokedAt != null) {
      return false;
    }
    revokedAt = now;
    return true;
  }
}
