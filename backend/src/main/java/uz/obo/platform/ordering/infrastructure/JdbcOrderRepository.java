package uz.obo.platform.ordering.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.ordering.domain.Buyer;
import uz.obo.platform.ordering.domain.DeliveryMethod;
import uz.obo.platform.ordering.domain.Fulfillment;
import uz.obo.platform.ordering.domain.OrderReceipt;
import uz.obo.platform.ordering.domain.OrderRepository;
import uz.obo.platform.ordering.domain.OrderStatus;
import uz.obo.platform.ordering.domain.PaymentCheckout;
import uz.obo.platform.ordering.domain.StoredQuote;

/**
 * Order rows are written once and never changed (the database enforces it), so they are written
 * with plain SQL that shows exactly what is stored, PostgreSQL types included.
 */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
class JdbcOrderRepository implements OrderRepository {

  private static final Duration REMEMBERED_FOR = Duration.ofDays(365);

  private final JdbcClient jdbc;

  JdbcOrderRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public void lock(String name) {
    jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:name, 0))::text")
        .param("name", name)
        .query(String.class)
        .single();
  }

  @Override
  public Optional<Remembered> findRemembered(String scope, String key) {
    return jdbc.sql(
            """
            SELECT request_hash, status = 'COMPLETED' AS completed,
              coalesce(response_code, 0) AS response_code, response::text AS response
            FROM idempotency_records WHERE scope = :scope AND key = :key
            """)
        .param("scope", scope)
        .param("key", key)
        .query((row, index) ->
            new Remembered(
                row.getString("request_hash"),
                row.getBoolean("completed"),
                row.getInt("response_code"),
                row.getString("response")))
        .optional();
  }

  @Override
  public void remember(
      String scope,
      String key,
      String requestHash,
      UUID actorId,
      int responseCode,
      String responseJson,
      Instant now) {
    jdbc.sql(
            """
            INSERT INTO idempotency_records (scope, key, request_hash, actor_id, status,
              response_code, response, created_at, updated_at, expires_at)
            VALUES (:scope, :key, :requestHash, :actorId, 'COMPLETED', :responseCode,
              CAST(:response AS jsonb), :now, :now, :expiresAt)
            """)
        .param("scope", scope)
        .param("key", key)
        .param("requestHash", requestHash)
        .param("actorId", actorId)
        .param("responseCode", responseCode)
        .param("response", responseJson)
        .param("now", Timestamp.from(now))
        .param("expiresAt", Timestamp.from(now.plus(REMEMBERED_FOR)))
        .update();
  }

  @Override
  public Optional<StoredQuote> lockQuote(String tokenHash) {
    return jdbc.sql(
            """
            SELECT actor_user_id, actor_session_hash, credential_version, guest_context_hash,
              request_json::text AS request_json, snapshot_json::text AS snapshot_json,
              created_at, expires_at
            FROM checkout_quotes WHERE token_hash = :tokenHash FOR UPDATE
            """)
        .param("tokenHash", tokenHash)
        .query((row, index) ->
            new StoredQuote(
                row.getObject("actor_user_id", UUID.class),
                row.getString("actor_session_hash"),
                (Integer) row.getObject("credential_version"),
                row.getString("guest_context_hash"),
                row.getString("request_json"),
                row.getString("snapshot_json"),
                row.getTimestamp("created_at").toInstant(),
                row.getTimestamp("expires_at").toInstant()))
        .optional();
  }

  @Override
  public boolean orderExistsForQuote(String quoteHash) {
    return jdbc.sql("SELECT EXISTS (SELECT 1 FROM orders WHERE checkout_quote_hash = :hash)")
        .param("hash", quoteHash)
        .query(Boolean.class)
        .single();
  }

  @Override
  public Optional<UUID> paymentCheckoutForQuote(UUID customerId, String quoteHash) {
    return jdbc.sql(
            "SELECT id FROM payment_checkouts WHERE customer_id = :customer AND quote_hash = :hash")
        .param("customer", customerId)
        .param("hash", quoteHash)
        .query(UUID.class)
        .optional();
  }

  @Override
  public Optional<UUID> openPaymentCheckout(UUID customerId, Instant now) {
    return jdbc.sql(
            """
            SELECT id FROM payment_checkouts
            WHERE customer_id = :customer AND expires_at > :now AND finalized_at IS NULL
            ORDER BY created_at DESC LIMIT 1
            """)
        .param("customer", customerId)
        .param("now", Timestamp.from(now))
        .query(UUID.class)
        .optional();
  }

  @Override
  public boolean paymentFinalizedSince(UUID customerId, Instant since) {
    return jdbc.sql(
            """
            SELECT EXISTS (SELECT 1 FROM payment_checkouts
              WHERE customer_id = :customer AND finalized_at >= :since)
            """)
        .param("customer", customerId)
        .param("since", Timestamp.from(since))
        .query(Boolean.class)
        .single();
  }

  @Override
  public void createPaymentCheckout(
      UUID id,
      String number,
      UUID customerId,
      String quoteHash,
      UUID assetId,
      String quoteJson,
      Instant now,
      Instant expiresAt) {
    jdbc.sql(
            """
            INSERT INTO payment_checkouts (id, number, customer_id, quote_hash, asset_id,
              quote_snapshot, inventory_workflow, created_at, expires_at)
            VALUES (:id, :number, :customer, :quoteHash, :asset, CAST(:quote AS jsonb), 'LEGACY',
              :now, :expiresAt)
            """)
        .param("id", id)
        .param("number", number)
        .param("customer", customerId)
        .param("quoteHash", quoteHash)
        .param("asset", assetId)
        .param("quote", quoteJson)
        .param("now", Timestamp.from(now))
        .param("expiresAt", Timestamp.from(expiresAt))
        .update();
  }

  @Override
  public Optional<PaymentCheckout> findPaymentCheckout(
      UUID customerId, UUID id, boolean forUpdate) {
    return jdbc.sql(
            """
            SELECT id, number, quote_hash, asset_id, quote_snapshot::text AS snapshot, created_at,
              expires_at, finalized_at
            FROM payment_checkouts WHERE id = :id AND customer_id = :customer
            """
                + (forUpdate ? "FOR UPDATE" : ""))
        .param("id", id)
        .param("customer", customerId)
        .query((row, index) ->
            new PaymentCheckout(
                row.getObject("id", UUID.class),
                row.getString("number"),
                row.getString("quote_hash"),
                row.getObject("asset_id", UUID.class),
                row.getString("snapshot"),
                row.getTimestamp("created_at").toInstant(),
                row.getTimestamp("expires_at").toInstant(),
                row.getTimestamp("finalized_at") == null
                    ? null
                    : row.getTimestamp("finalized_at").toInstant()))
        .optional();
  }

  @Override
  public void finalizePaymentCheckout(UUID id, Instant now) {
    jdbc.sql(
            """
            UPDATE payment_checkouts SET finalized_order_id = :id, finalized_at = :now
            WHERE id = :id
            """)
        .param("id", id)
        .param("now", Timestamp.from(now))
        .update();
  }

  @Override
  public Optional<OrderReceipt> findOrder(UUID id) {
    return jdbc.sql(RECEIPT + "WHERE id = :id").param("id", id).query(this::receipt).optional();
  }

  @Override
  public void createOrder(
      OrderReceipt receipt,
      Buyer buyer,
      Fulfillment fulfillment,
      List<NewOrderItem> items,
      String quoteHash,
      String publicTokenHash,
      Instant now) {
    Buyer.Customer customer = buyer instanceof Buyer.Customer signedIn ? signedIn : null;
    UUID actorId = customer == null ? null : customer.userId();
    Timestamp at = Timestamp.from(now);
    jdbc.sql(
            """
            INSERT INTO orders (id, number, public_token_hash, checkout_quote_hash, origin,
              customer_id, created_by_id, contact_name, contact_phone, delivery_method, car_number,
              delivery_address, delivery_details, note, requested_at, inventory_workflow, status,
              current_revision, total_uzs, created_at, updated_at)
            VALUES (:id, :number, :publicTokenHash, :quoteHash, CAST(:origin AS "OrderOrigin"),
              :customerId, :actorId, :contactName, :contactPhone,
              CAST(:deliveryMethod AS "DeliveryMethod"), :carNumber, :deliveryAddress,
              :deliveryDetails, :note, :requestedAt, 'LEGACY', 'NEW', 1, :total, :now, :now)
            """)
        .param("id", receipt.id())
        .param("number", receipt.number())
        .param("publicTokenHash", publicTokenHash)
        .param("quoteHash", quoteHash)
        .param("origin", customer == null ? "GUEST" : "CUSTOMER")
        .param("customerId", customer == null ? null : customer.customerId())
        .param("actorId", actorId)
        .param("contactName", fulfillment.contactName())
        .param("contactPhone", fulfillment.contactPhone())
        .param("deliveryMethod", fulfillment.deliveryMethod().name())
        .param("carNumber", fulfillment.carNumber())
        .param("deliveryAddress", fulfillment.deliveryAddress())
        .param("deliveryDetails", fulfillment.deliveryDetails())
        .param("note", fulfillment.note())
        .param(
            "requestedAt",
            fulfillment.requestedAt() == null ? null : Timestamp.from(fulfillment.requestedAt()))
        .param("total", receipt.totalUzs())
        .param("now", at)
        .update();
    jdbc.sql(
            """
            INSERT INTO order_revisions (order_id, revision, total_uzs, actor_id, created_at)
            VALUES (:order, 1, :total, :actorId, :now)
            """)
        .param("order", receipt.id())
        .param("total", receipt.totalUzs())
        .param("actorId", actorId)
        .param("now", at)
        .update();
    int position = 0;
    for (NewOrderItem item : items) {
      jdbc.sql(
              """
              INSERT INTO order_items (order_id, revision, position, product_id, sku_snapshot,
                name_ru_snapshot, name_uz_snapshot, pack_type_snapshot, pieces_per_box_snapshot,
                blocks_per_box_snapshot, pieces_per_block_snapshot, unit, quantity, unit_price_uzs,
                line_total_uzs, fulfilled_quantity, created_at)
              VALUES (:order, 1, :position, :product, :sku, :nameRu, :nameUz,
                CAST(:packType AS "PackType"), :piecesPerBox, :blocksPerBox, :piecesPerBlock,
                CAST(:unit AS "SaleUnit"), :quantity, :unitPrice, :lineTotal, 0, :now)
              """)
          .param("order", receipt.id())
          .param("position", ++position)
          .param("product", item.productId())
          .param("sku", item.sku())
          .param("nameRu", item.nameRu())
          .param("nameUz", item.nameUz())
          .param("packType", item.packType().name())
          .param("piecesPerBox", item.piecesPerBox())
          .param("blocksPerBox", item.blocksPerBox())
          .param("piecesPerBlock", item.piecesPerBlock())
          .param("unit", item.unit().name())
          .param("quantity", item.quantity())
          .param("unitPrice", item.unitPriceUzs())
          .param("lineTotal", item.lineTotalUzs())
          .param("now", at)
          .update();
    }
    UUID eventId = UUID.randomUUID();
    jdbc.sql(
            """
            INSERT INTO order_events (id, order_id, actor_id, action, to_status, revision,
              created_at)
            VALUES (:id, :order, :actorId, 'ORDER_CREATED', 'NEW', 1, :now)
            """)
        .param("id", eventId)
        .param("order", receipt.id())
        .param("actorId", actorId)
        .param("now", at)
        .update();
    // Picked up by the notification worker, which tells the shop about the new order.
    jdbc.sql(
            """
            INSERT INTO notification_outbox (event_id, event_key, payload, created_at, updated_at,
              next_attempt_at)
            VALUES (:event, :key, jsonb_build_object('kind', 'ORDER_CREATED', 'orderId', :orderId,
              'number', :number, 'origin', :origin, 'totalUzs', :total, 'lineCount', :lines,
              'deliveryMethod', :deliveryMethod), :now, :now, :now)
            """)
        .param("event", eventId)
        .param("key", "order:" + receipt.id() + ":created:v1")
        .param("orderId", receipt.id().toString())
        .param("number", receipt.number())
        .param("origin", customer == null ? "GUEST" : "CUSTOMER")
        .param("total", Long.toString(receipt.totalUzs()))
        .param("lines", items.size())
        .param("deliveryMethod", fulfillment.deliveryMethod().name())
        .param("now", at)
        .update();
  }

  @Override
  public Optional<OrderReceipt> findGuestOrder(String publicTokenHash) {
    return jdbc.sql(RECEIPT + "WHERE public_token_hash = :hash AND origin = 'GUEST'")
        .param("hash", publicTokenHash)
        .query(this::receipt)
        .optional();
  }

  private static final String RECEIPT =
      """
      SELECT id, number, total_uzs, delivery_method::text AS delivery_method,
        status::text AS status, created_at
      FROM orders
      """;

  private OrderReceipt receipt(ResultSet row, int index) throws SQLException {
    return new OrderReceipt(
        row.getObject("id", UUID.class),
        row.getString("number"),
        row.getLong("total_uzs"),
        DeliveryMethod.valueOf(row.getString("delivery_method")),
        OrderStatus.valueOf(row.getString("status")),
        row.getTimestamp("created_at").toInstant());
  }
}
