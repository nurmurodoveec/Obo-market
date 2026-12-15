package uz.obo.platform.payment.infrastructure;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.payment.domain.QrAsset;
import uz.obo.platform.payment.domain.QrAssets;

@Repository
class JdbcQrAssets implements QrAssets {

  private final JdbcClient jdbc;

  JdbcQrAssets(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public Setting lock() {
    jdbc.sql("SELECT id FROM payment_qr_configuration WHERE id = 'obo' FOR SHARE")
        .query(String.class)
        .list();
    return jdbc.sql(
            """
            SELECT c.enabled, a.id, a.storage_key, a.sha256, a.size_bytes, a.width, a.height,
              a.created_at
            FROM payment_qr_configuration c
            LEFT JOIN payment_qr_assets a ON a.id = c.asset_id
            WHERE c.id = 'obo'
            """)
        .query((row, index) ->
            new Setting(
                row.getObject("id", UUID.class) == null
                    ? Optional.empty()
                    : Optional.of(
                        new QrAsset(
                            row.getObject("id", UUID.class),
                            row.getString("storage_key"),
                            row.getString("sha256"),
                            row.getInt("size_bytes"),
                            row.getInt("width"),
                            row.getInt("height"),
                            row.getTimestamp("created_at").toInstant())),
                row.getBoolean("enabled")))
        .optional()
        .orElseGet(() -> new Setting(Optional.empty(), false));
  }
}
