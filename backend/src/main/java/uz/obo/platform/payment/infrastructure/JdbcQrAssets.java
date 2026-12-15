package uz.obo.platform.payment.infrastructure;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.payment.domain.QrAssets;

@Repository
class JdbcQrAssets implements QrAssets {

  private final JdbcClient jdbc;

  JdbcQrAssets(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public Optional<UUID> lockEnabledAsset(String approvedHash) {
    jdbc.sql("SELECT id FROM payment_qr_configuration WHERE id = 'obo' FOR SHARE")
        .query(String.class)
        .list();
    return jdbc.sql(
            """
            SELECT a.id FROM payment_qr_configuration c
            JOIN payment_qr_assets a ON a.id = c.asset_id
            WHERE c.id = 'obo' AND c.enabled AND a.sha256 = :approved
            """)
        .param("approved", approvedHash)
        .query(UUID.class)
        .optional();
  }
}
