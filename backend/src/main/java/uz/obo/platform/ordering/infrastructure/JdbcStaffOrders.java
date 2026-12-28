package uz.obo.platform.ordering.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.page.PageResult;
import uz.obo.platform.ordering.domain.DeliveryMethod;
import uz.obo.platform.ordering.domain.OrderOrigin;
import uz.obo.platform.ordering.domain.OrderReceipt;
import uz.obo.platform.ordering.domain.OrderRecord;
import uz.obo.platform.ordering.domain.OrderStatus;
import uz.obo.platform.ordering.domain.StaffOrder;
import uz.obo.platform.ordering.domain.StaffOrderFilter;
import uz.obo.platform.ordering.domain.StaffOrders;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
class JdbcStaffOrders implements StaffOrders {

  private static final TypeReference<Map<String, Object>> JSON_OBJECT = new TypeReference<>() {};

  private static final String ORDER_COLUMNS =
      """
      o.id, o.number, o.total_uzs, o.delivery_method::text AS delivery_method,
      o.status::text AS status, o.created_at, o.origin::text AS origin, o.version, o.updated_at,
      o.inventory_workflow, o.requested_at, o.contact_name, o.contact_phone,
      c.id AS customer_pk, c.display_name AS customer_name, cu.phone AS customer_phone
      """;

  private static final String ORDER_TABLES =
      """
      FROM orders o
      LEFT JOIN customers c ON c.id = o.customer_id
      LEFT JOIN users cu ON cu.id = c.user_id
      """;

  /** Who did it, with the name they are known by. */
  private static final String ACTOR_COLUMNS =
      """
      a.id AS actor_pk, a.role::text AS actor_role,
      coalesce(a.login, ac.display_name, ae.display_name, a.role::text) AS actor_label
      """;

  private static final String ACTOR_TABLES =
      """
      LEFT JOIN users a ON a.id = x.actor_id
      LEFT JOIN customers ac ON ac.user_id = a.id
      LEFT JOIN employees ae ON ae.user_id = a.id
      """;

  private final JdbcClient jdbc;
  private final JsonMapper json;

  JdbcStaffOrders(JdbcClient jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  @Override
  public StaffOrder.Overview overview() {
    Map<String, Long> counts = new LinkedHashMap<>();
    jdbc.sql("SELECT status::text AS status, count(*) AS orders FROM orders GROUP BY status")
        .query((row, index) -> counts.put(row.getString("status"), row.getLong("orders")))
        .list();
    // The whole signed history of each customer: neither single entries nor unfinished orders.
    long customersWithDebt =
        jdbc.sql(
                """
                SELECT count(*) FROM (SELECT customer_id FROM customer_ledger
                  GROUP BY customer_id HAVING sum(amount_uzs) > 0) AS customers_with_debt
                """)
            .query(Long.class)
            .single();
    String permanentDebt =
        jdbc.sql(
                """
                SELECT coalesce(sum(balance), 0)::text FROM
                  (SELECT l.customer_id, sum(l.amount_uzs::numeric) AS balance
                   FROM customer_ledger l JOIN customers c ON c.id = l.customer_id
                   WHERE c.wholesale_approved
                   GROUP BY l.customer_id HAVING sum(l.amount_uzs::numeric) > 0) AS debt
                """)
            .query(String.class)
            .single();
    return new StaffOrder.Overview(
        counts.getOrDefault("NEW", 0L),
        counts.getOrDefault("CONFIRMED", 0L),
        counts.getOrDefault("PREPARING", 0L) + counts.getOrDefault("PICKING", 0L),
        counts.getOrDefault("READY", 0L),
        counts.getOrDefault("COMPLETED", 0L) + counts.getOrDefault("ISSUED", 0L),
        customersWithDebt,
        permanentDebt);
  }

  @Override
  public PageResult<StaffOrder.Summary> list(StaffOrderFilter filter, PageQuery page) {
    StringBuilder where = new StringBuilder(" WHERE true");
    Map<String, Object> params = new LinkedHashMap<>();
    filter
        .createdBy()
        .ifPresent(account -> {
          where.append(" AND o.created_by_id = :createdBy");
          params.put("createdBy", account);
        });
    filter
        .status()
        .ifPresent(status -> {
          where.append(" AND o.status = CAST(:status AS \"OrderStatus\")");
          params.put("status", status.name());
        });
    filter
        .customerId()
        .ifPresent(customer -> {
          where.append(" AND o.customer_id = :customer");
          params.put("customer", customer);
        });
    filter
        .from()
        .ifPresent(from -> {
          where.append(" AND o.created_at >= :from");
          params.put("from", Timestamp.from(from));
        });
    filter
        .to()
        .ifPresent(to -> {
          where.append(" AND o.created_at < :to");
          params.put("to", Timestamp.from(to));
        });
    filter
        .search()
        .ifPresent(search -> {
          where.append(
              """
               AND (o.number ILIKE :search ESCAPE '\\' OR o.contact_name ILIKE :search ESCAPE '\\'
                 OR o.contact_phone LIKE :search ESCAPE '\\'
                 OR c.display_name ILIKE :search ESCAPE '\\')
              """);
          params.put("search", "%" + escapeLike(search) + "%");
        });
    String order =
        switch (filter.sort()) {
          case CREATED_DESC -> "o.created_at DESC, o.id DESC";
          case CREATED_ASC -> "o.created_at ASC, o.id ASC";
          case TOTAL_DESC -> "o.total_uzs DESC, o.created_at DESC, o.id DESC";
          case TOTAL_ASC -> "o.total_uzs ASC, o.created_at DESC, o.id DESC";
        };
    List<StaffOrder.Summary> rows =
        jdbc.sql(
                "SELECT "
                    + ORDER_COLUMNS
                    + """
                    , s.mode AS settlement_mode,
                      (SELECT coalesce(sum(coalesce(
                           (SELECT pc.amount_uzs FROM payment_corrections pc
                            WHERE pc.payment_id = p.id ORDER BY pc.revision DESC LIMIT 1),
                           p.amount_uzs)), 0)
                       FROM order_payments p WHERE p.order_id = o.id) AS paid_uzs
                    """
                    + ORDER_TABLES
                    + " LEFT JOIN order_settlements s ON s.order_id = o.id"
                    + where
                    + " ORDER BY "
                    + order
                    + " LIMIT :limit OFFSET :offset")
            .params(params)
            .param("limit", page.limit())
            .param("offset", page.offset())
            .query((row, index) ->
                new StaffOrder.Summary(
                    receipt(row),
                    OrderOrigin.valueOf(row.getString("origin")),
                    row.getInt("version"),
                    row.getTimestamp("updated_at").toInstant(),
                    row.getString("inventory_workflow"),
                    instant(row, "requested_at"),
                    row.getString("contact_name"),
                    row.getString("contact_phone"),
                    customer(row),
                    row.getString("settlement_mode"),
                    row.getBigDecimal("paid_uzs").toBigIntegerExact()))
            .list();
    long total =
        jdbc.sql("SELECT count(*) " + ORDER_TABLES + where)
            .params(params)
            .query(Long.class)
            .single();
    return new PageResult<>(rows, total);
  }

  @Override
  public Optional<StaffOrder> find(UUID orderId) {
    return jdbc.sql(
            "SELECT "
                + ORDER_COLUMNS
                + """
                , o.current_revision, o.created_by_id, o.car_number, o.delivery_address,
                  o.delivery_details, o.note
                """
                + ORDER_TABLES
                + " WHERE o.id = :id")
        .param("id", orderId)
        .query((row, index) ->
            new StaffOrder(
                receipt(row),
                OrderOrigin.valueOf(row.getString("origin")),
                row.getInt("current_revision"),
                row.getInt("version"),
                row.getTimestamp("updated_at").toInstant(),
                row.getString("inventory_workflow"),
                row.getObject("created_by_id", UUID.class),
                new OrderRecord.Delivery(
                    row.getString("contact_name"),
                    row.getString("contact_phone"),
                    row.getString("car_number"),
                    row.getString("delivery_address"),
                    row.getString("delivery_details"),
                    row.getString("note"),
                    instant(row, "requested_at")),
                customer(row),
                stockCommitted(orderId),
                allocations(orderId),
                revisions(orderId),
                events(orderId)))
        .optional();
  }

  private boolean stockCommitted(UUID orderId) {
    return jdbc.sql("SELECT EXISTS (SELECT 1 FROM order_inventory_commits WHERE order_id = :id)")
        .param("id", orderId)
        .query(Boolean.class)
        .single();
  }

  private List<StaffOrder.Allocation> allocations(UUID orderId) {
    return jdbc.sql(
            """
            SELECT position, stock_item_id, location_id, product_id, quantity_pieces::text AS pieces,
              item_code_snapshot, item_kind_snapshot, item_names_snapshot::text AS names,
              location_name_snapshot
            FROM order_inventory_allocations WHERE order_id = :id
            ORDER BY position, location_id, stock_item_id
            """)
        .param("id", orderId)
        .query((row, index) ->
            new StaffOrder.Allocation(
                row.getInt("position"),
                row.getObject("stock_item_id", UUID.class),
                row.getObject("location_id", UUID.class),
                row.getObject("product_id", UUID.class),
                row.getString("pieces"),
                row.getString("item_code_snapshot"),
                row.getString("item_kind_snapshot"),
                object(row.getString("names")),
                row.getString("location_name_snapshot")))
        .list();
  }

  /** Every revision, newest first, each with its lines in order. */
  private List<StaffOrder.Revision> revisions(UUID orderId) {
    Map<Integer, List<StaffOrder.Line>> lines = new LinkedHashMap<>();
    jdbc.sql(
            "SELECT i.revision, i.position, "
                + OrderLineRows.COLUMNS
                + " FROM order_items i WHERE i.order_id = :id ORDER BY i.revision, i.position")
        .param("id", orderId)
        .query((row, index) ->
            lines
                .computeIfAbsent(row.getInt("revision"), revision -> new ArrayList<>())
                .add(new StaffOrder.Line(row.getInt("position"), OrderLineRows.line(row))))
        .list();
    return jdbc.sql(
            "SELECT x.revision, x.total_uzs, x.reason, x.created_at, "
                + ACTOR_COLUMNS
                + " FROM order_revisions x "
                + ACTOR_TABLES
                + " WHERE x.order_id = :id ORDER BY x.revision DESC")
        .param("id", orderId)
        .query((row, index) ->
            new StaffOrder.Revision(
                row.getInt("revision"),
                row.getLong("total_uzs"),
                actor(row),
                row.getString("reason"),
                row.getTimestamp("created_at").toInstant(),
                lines.getOrDefault(row.getInt("revision"), List.of())))
        .list();
  }

  private List<StaffOrder.Event> events(UUID orderId) {
    return jdbc.sql(
            """
            SELECT x.id, x.action, x.from_status::text AS from_status,
              x.to_status::text AS to_status, x.revision, x.reason, x.created_at,
              x.details::text AS details,
            """
                + ACTOR_COLUMNS
                + " FROM order_events x "
                + ACTOR_TABLES
                + " WHERE x.order_id = :id ORDER BY x.created_at, x.id")
        .param("id", orderId)
        .query((row, index) ->
            new StaffOrder.Event(
                row.getObject("id", UUID.class),
                row.getString("action"),
                status(row.getString("from_status")),
                status(row.getString("to_status")),
                (Integer) row.getObject("revision"),
                row.getString("reason"),
                row.getTimestamp("created_at").toInstant(),
                actor(row),
                object(row.getString("details"))))
        .list();
  }

  @Override
  public void lock(UUID orderId) {
    jdbc.sql("SELECT id FROM orders WHERE id = :id FOR UPDATE")
        .param("id", orderId)
        .query(UUID.class)
        .optional();
  }

  @Override
  public void changeStatus(
      StaffOrder order, OrderStatus status, String reason, UUID actorId, Instant now) {
    UUID id = order.receipt().id();
    String from = order.receipt().status().name();
    int version = order.version();
    jdbc.sql(
            """
            UPDATE orders SET status = CAST(:status AS "OrderStatus"), version = version + 1,
              updated_at = :now
            WHERE id = :id
            """)
        .param("status", status.name())
        .param("now", Timestamp.from(now))
        .param("id", id)
        .update();
    jdbc.sql(
            """
            INSERT INTO order_events (order_id, actor_id, action, from_status, to_status, revision,
              reason, details, created_at)
            VALUES (:id, :actor, 'ORDER_STATUS_CHANGED', CAST(:from AS "OrderStatus"),
              CAST(:to AS "OrderStatus"), :revision, :reason, CAST(:details AS jsonb), :now)
            """)
        .param("id", id)
        .param("actor", actorId)
        .param("from", from)
        .param("to", status.name())
        .param("revision", order.currentRevision())
        .param("reason", reason, Types.VARCHAR)
        .param("details", json.writeValueAsString(versions("fromVersion", version, "toVersion")))
        .param("now", Timestamp.from(now))
        .update();
    jdbc.sql(
            """
            INSERT INTO audit_log (actor_id, actor_role, action, entity_type, entity_id, before,
              after, reason, created_at)
            VALUES (:actor, 'ADMIN', 'ORDER_STATUS_CHANGED', 'Order', :entity,
              CAST(:before AS jsonb), CAST(:after AS jsonb), :reason, :now)
            """)
        .param("actor", actorId)
        .param("entity", id.toString())
        .param("before", json.writeValueAsString(state(from, version)))
        .param("after", json.writeValueAsString(state(status.name(), version + 1)))
        .param("reason", reason, Types.VARCHAR)
        .param("now", Timestamp.from(now))
        .update();
  }

  @Override
  public void correct(
      StaffOrder order,
      List<StaffOrder.LineChange> kept,
      long totalUzs,
      String reason,
      UUID actorId,
      Instant now) {
    UUID id = order.receipt().id();
    String status = order.receipt().status().name();
    int version = order.version();
    int from = order.currentRevision();
    int revision = from + 1;
    String before = Long.toString(order.receipt().totalUzs());
    String total = Long.toString(totalUzs);
    jdbc.sql(
            """
            INSERT INTO order_revisions (order_id, revision, total_uzs, actor_id, reason, created_at)
            VALUES (:id, :revision, :total, :actor, :reason, :now)
            """)
        .param("id", id)
        .param("revision", revision)
        .param("total", totalUzs)
        .param("actor", actorId)
        .param("reason", reason)
        .param("now", Timestamp.from(now))
        .update();
    for (StaffOrder.LineChange line : kept) {
      jdbc.sql(
              """
              INSERT INTO order_items (order_id, revision, position, product_id, sku_snapshot,
                name_ru_snapshot, name_uz_snapshot, name_en_snapshot, name_uzc_snapshot,
                pack_type_snapshot, pieces_per_box_snapshot, blocks_per_box_snapshot,
                pieces_per_block_snapshot, variant_id, variant_kind_snapshot,
                variant_name_ru_snapshot, variant_name_uz_snapshot, variant_name_uzc_snapshot,
                variant_name_en_snapshot, unit, quantity, unit_price_uzs, line_total_uzs,
                fulfilled_quantity, fulfillment_source, created_at)
              SELECT order_id, :revision, position, product_id, sku_snapshot,
                name_ru_snapshot, name_uz_snapshot, name_en_snapshot, name_uzc_snapshot,
                pack_type_snapshot, pieces_per_box_snapshot, blocks_per_box_snapshot,
                pieces_per_block_snapshot, variant_id, variant_kind_snapshot,
                variant_name_ru_snapshot, variant_name_uz_snapshot, variant_name_uzc_snapshot,
                variant_name_en_snapshot, unit, :quantity, unit_price_uzs,
                unit_price_uzs * CAST(:quantity AS bigint), :fulfilled,
                CAST(:source AS "FulfillmentSource"), :now
              FROM order_items
              WHERE order_id = :id AND revision = :from AND position = :position
              """)
          .param("revision", revision)
          .param("quantity", line.quantity())
          .param("fulfilled", line.fulfilledQuantity())
          .param("source", line.fulfillmentSource(), Types.VARCHAR)
          .param("now", Timestamp.from(now))
          .param("id", id)
          .param("from", from)
          .param("position", line.position())
          .update();
    }
    jdbc.sql(
            """
            UPDATE orders SET current_revision = :revision, total_uzs = :total,
              version = version + 1, updated_at = :now
            WHERE id = :id
            """)
        .param("revision", revision)
        .param("total", totalUzs)
        .param("now", Timestamp.from(now))
        .param("id", id)
        .update();
    Map<String, Object> details = versions("fromVersion", version, "toVersion");
    details.put("fromRevision", from);
    details.put("beforeTotalUzs", before);
    details.put("totalUzs", total);
    jdbc.sql(
            """
            INSERT INTO order_events (order_id, actor_id, action, from_status, to_status, revision,
              reason, details, created_at)
            VALUES (:id, :actor, 'ORDER_CORRECTED', CAST(:status AS "OrderStatus"),
              CAST(:status AS "OrderStatus"), :revision, :reason, CAST(:details AS jsonb), :now)
            """)
        .param("id", id)
        .param("actor", actorId)
        .param("status", status)
        .param("revision", revision)
        .param("reason", reason)
        .param("details", json.writeValueAsString(details))
        .param("now", Timestamp.from(now))
        .update();
    jdbc.sql(
            """
            INSERT INTO audit_log (actor_id, actor_role, action, entity_type, entity_id, before,
              after, reason, created_at)
            VALUES (:actor, 'ADMIN', 'ORDER_CORRECTED', 'Order', :entity,
              CAST(:before AS jsonb), CAST(:after AS jsonb), :reason, :now)
            """)
        .param("actor", actorId)
        .param("entity", id.toString())
        .param("before", json.writeValueAsString(revised(from, version, before)))
        .param("after", json.writeValueAsString(revised(revision, version + 1, total)))
        .param("reason", reason)
        .param("now", Timestamp.from(now))
        .update();
  }

  private static Map<String, Object> revised(int revision, int version, String totalUzs) {
    Map<String, Object> state = new LinkedHashMap<>();
    state.put("revision", revision);
    state.put("version", version);
    state.put("totalUzs", totalUzs);
    return state;
  }

  private static Map<String, Object> versions(String before, int version, String after) {
    Map<String, Object> versions = new LinkedHashMap<>();
    versions.put(before, version);
    versions.put(after, version + 1);
    return versions;
  }

  private static Map<String, Object> state(String status, int version) {
    Map<String, Object> state = new LinkedHashMap<>();
    state.put("status", status);
    state.put("version", version);
    return state;
  }

  private Map<String, Object> object(String text) {
    return text == null ? Map.of() : json.readValue(text, JSON_OBJECT);
  }

  private static OrderReceipt receipt(ResultSet row) throws SQLException {
    return new OrderReceipt(
        row.getObject("id", UUID.class),
        row.getString("number"),
        row.getLong("total_uzs"),
        DeliveryMethod.valueOf(row.getString("delivery_method")),
        OrderStatus.valueOf(row.getString("status")),
        row.getTimestamp("created_at").toInstant());
  }

  private static StaffOrder.Customer customer(ResultSet row) throws SQLException {
    UUID id = row.getObject("customer_pk", UUID.class);
    return id == null
        ? null
        : new StaffOrder.Customer(
            id, row.getString("customer_name"), row.getString("customer_phone"));
  }

  private static StaffOrder.Actor actor(ResultSet row) throws SQLException {
    UUID id = row.getObject("actor_pk", UUID.class);
    return id == null
        ? null
        : new StaffOrder.Actor(id, row.getString("actor_role"), row.getString("actor_label"));
  }

  private static OrderStatus status(String name) {
    return name == null ? null : OrderStatus.valueOf(name);
  }

  private static Instant instant(ResultSet row, String column) throws SQLException {
    Timestamp value = row.getTimestamp(column);
    return value == null ? null : value.toInstant();
  }

  private static String escapeLike(String text) {
    return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }
}
