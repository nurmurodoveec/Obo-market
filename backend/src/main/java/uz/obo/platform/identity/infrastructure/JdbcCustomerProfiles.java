package uz.obo.platform.identity.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import uz.obo.platform.common.contact.PhoneNumber;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.identity.domain.customer.CustomerProfile;
import uz.obo.platform.identity.domain.customer.CustomerProfiles;

/**
 * Customers' profiles in the tables the system being replaced uses, written the way it writes them:
 * the same locks in the same order, the same rows changed, the same line in the audit log.
 */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
class JdbcCustomerProfiles implements CustomerProfiles {

  private static final String NOT_FOUND = "The customer profile was not found";

  /**
   * A profile with the version of its account's credentials. The account is always a customer's:
   * the database lets no other have a profile ({@code customers_user_id_role_fkey}).
   */
  private static final String PROFILE =
      """
      SELECT c.id, c.user_id, c.display_name, c.profile_version, u.phone, u.credential_version
      FROM customers c JOIN users u ON u.id = c.user_id
      WHERE c.id = :id
      """;

  private final JdbcClient jdbc;
  private final JsonMapper json;

  JdbcCustomerProfiles(JdbcClient jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  private record Stored(CustomerProfile profile, int credentialVersion) {}

  @Override
  public Optional<CustomerProfile> find(UUID customerId) {
    return stored(customerId).map(Stored::profile);
  }

  @Override
  public CustomerProfile change(
      UUID customerId,
      String displayName,
      PhoneNumber phone,
      int expectedVersion,
      String reason,
      UUID administratorId,
      Instant now) {
    UUID userId =
        jdbc.sql("SELECT user_id FROM customers WHERE id = :id")
            .param("id", customerId)
            .query(UUID.class)
            .optional()
            .orElseThrow(JdbcCustomerProfiles::notFound);
    // The account before the profile: the order sign-in and every other change to an account take.
    jdbc.sql("SELECT id FROM users WHERE id = :id FOR UPDATE")
        .param("id", userId)
        .query(UUID.class)
        .list();
    jdbc.sql("SELECT id FROM customers WHERE id = :id FOR UPDATE")
        .param("id", customerId)
        .query(UUID.class)
        .list();
    Stored before = stored(customerId).orElseThrow(JdbcCustomerProfiles::notFound);
    boolean phoneChanges =
        before
            .profile()
            .requireChange(expectedVersion, displayName, phone, before.credentialVersion());
    if (phoneChanges) {
      // A new credential version: the database ends every session of the account with it.
      jdbc.sql(
              """
              UPDATE users
              SET phone = :phone, credential_version = credential_version + 1, updated_at = :now
              WHERE id = :id
              """)
          .param("phone", phone.value())
          .param("now", Timestamp.from(now))
          .param("id", userId)
          .update();
    }
    jdbc.sql(
            """
            UPDATE customers SET display_name = :name, profile_version = profile_version + 1
            WHERE id = :id
            """)
        .param("name", displayName)
        .param("id", customerId)
        .update();
    CustomerProfile after = stored(customerId).orElseThrow().profile();
    record(before.profile(), after, phoneChanges, reason, administratorId, now);
    return after;
  }

  private Optional<Stored> stored(UUID customerId) {
    return jdbc.sql(PROFILE).param("id", customerId).query(JdbcCustomerProfiles::stored).optional();
  }

  private static Stored stored(ResultSet row, int rowNumber) throws SQLException {
    return new Stored(
        new CustomerProfile(
            row.getObject("id", UUID.class),
            row.getObject("user_id", UUID.class),
            row.getString("display_name"),
            new PhoneNumber(row.getString("phone")),
            row.getInt("profile_version")),
        row.getInt("credential_version"));
  }

  private void record(
      CustomerProfile before,
      CustomerProfile after,
      boolean phoneChanged,
      String reason,
      UUID administratorId,
      Instant now) {
    Map<String, Object> is = describe(after);
    is.put("phoneChanged", phoneChanged);
    is.put("sessionsRevoked", phoneChanged);
    jdbc.sql(
            """
            INSERT INTO audit_log (actor_id, actor_role, action, entity_type, entity_id, reason,
                before, after, created_at)
            VALUES (:actor, 'ADMIN', 'CUSTOMER_PROFILE_UPDATED', 'Customer', :entity, :reason,
                CAST(:before AS jsonb), CAST(:after AS jsonb), :now)
            """)
        .param("actor", administratorId)
        .param("entity", after.customerId().toString())
        .param("reason", reason)
        .param("before", json.writeValueAsString(describe(before)))
        .param("after", json.writeValueAsString(is))
        .param("now", Timestamp.from(now))
        .update();
  }

  private static Map<String, Object> describe(CustomerProfile profile) {
    Map<String, Object> described = new LinkedHashMap<>();
    described.put("displayName", profile.displayName());
    described.put("phone", profile.phone().value());
    described.put("version", profile.version());
    return described;
  }

  private static ApplicationException notFound() {
    return new ApplicationException(ErrorCode.NOT_FOUND, NOT_FOUND);
  }
}
