package uz.obo.platform.ordering.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import uz.obo.platform.ordering.domain.CheckoutContext;

@Entity
@Table(name = "checkout_contexts")
class CheckoutContextEntity {

  @Id
  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(name = "token_hash", length = 64, columnDefinition = "char(64)")
  private String tokenHash;

  @Column(name = "csrf_token", nullable = false)
  private String csrfToken;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "expires_at", nullable = false)
  private Instant expiresAt;

  protected CheckoutContextEntity() {}

  CheckoutContextEntity(CheckoutContext context) {
    this.tokenHash = context.tokenHash();
    this.csrfToken = context.csrfToken();
    this.createdAt = context.createdAt();
    this.expiresAt = context.expiresAt();
  }

  CheckoutContext toDomain() {
    return new CheckoutContext(tokenHash, csrfToken, createdAt, expiresAt);
  }
}
