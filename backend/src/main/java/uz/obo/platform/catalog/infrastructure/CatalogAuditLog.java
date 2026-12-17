package uz.obo.platform.catalog.infrastructure;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * The administrator's changes to the catalog in {@code audit_log}: who changed which record, and
 * how it was before and after. Lines are only ever added, in the caller's transaction.
 */
@Component
class CatalogAuditLog {

  private final JdbcClient jdbc;
  private final JsonMapper json;

  CatalogAuditLog(JdbcClient jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  /**
   * @param entityId the record the change was made to
   * @param before the record as it was; {@code null} for one that did not exist
   */
  void record(
      UUID administratorId,
      String action,
      UUID entityId,
      Map<String, Object> before,
      Map<String, Object> after,
      Instant now) {
    jdbc.sql(
            """
            INSERT INTO audit_log (actor_id, actor_role, action, entity_type, entity_id, before,
                after, created_at)
            VALUES (:actor, 'ADMIN', :action, 'CATALOG', :entity,
                CAST(:before AS jsonb), CAST(:after AS jsonb), :now)
            """)
        .param("actor", administratorId)
        .param("action", action)
        .param("entity", entityId.toString())
        .param("before", before == null ? null : json.writeValueAsString(before), Types.VARCHAR)
        .param("after", json.writeValueAsString(after))
        .param("now", Timestamp.from(now))
        .update();
  }
}
