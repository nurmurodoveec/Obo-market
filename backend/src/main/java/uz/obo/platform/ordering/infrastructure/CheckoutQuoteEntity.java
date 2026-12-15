package uz.obo.platform.ordering.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import uz.obo.platform.ordering.domain.Buyer;

/** A stored quote. The database refuses any later change to it. */
@Entity
@Table(name = "checkout_quotes")
class CheckoutQuoteEntity {

  @Id
  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(name = "token_hash", length = 64, columnDefinition = "char(64)")
  private String tokenHash;

  @Column(name = "actor_user_id")
  private UUID actorUserId;

  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(name = "actor_session_hash", length = 64, columnDefinition = "char(64)")
  private String actorSessionHash;

  @Column(name = "credential_version")
  private Integer credentialVersion;

  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(name = "guest_context_hash", length = 64, columnDefinition = "char(64)")
  private String guestContextHash;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "request_json", nullable = false)
  private String requestJson;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "snapshot_json", nullable = false)
  private String snapshotJson;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "expires_at", nullable = false)
  private Instant expiresAt;

  protected CheckoutQuoteEntity() {}

  CheckoutQuoteEntity(
      String tokenHash,
      Buyer buyer,
      String requestJson,
      String snapshotJson,
      Instant now,
      Instant expiresAt) {
    this.tokenHash = tokenHash;
    switch (buyer) {
      case Buyer.Customer customer -> {
        this.actorUserId = customer.userId();
        this.actorSessionHash = customer.sessionHash();
        this.credentialVersion = customer.credentialVersion();
      }
      case Buyer.Guest guest -> this.guestContextHash = guest.contextHash();
    }
    this.requestJson = requestJson;
    this.snapshotJson = snapshotJson;
    this.createdAt = now;
    this.expiresAt = expiresAt;
  }
}
