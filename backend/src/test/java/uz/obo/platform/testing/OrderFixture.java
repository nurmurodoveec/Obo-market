package uz.obo.platform.testing;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Writes orders for a test the way the system being replaced stores them: the order, its first
 * revision, its lines and the event of its creation.
 */
public final class OrderFixture {

  private final JdbcClient jdbc;

  public OrderFixture(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** A new order a guest placed, to be picked up at the shop, unless said otherwise. */
  public Row order() {
    return new Row();
  }

  public String statusOf(UUID order) {
    return jdbc.sql("SELECT status::text FROM orders WHERE id = ?")
        .param(order)
        .query(String.class)
        .single();
  }

  public int versionOf(UUID order) {
    return jdbc.sql("SELECT version FROM orders WHERE id = ?")
        .param(order)
        .query(Integer.class)
        .single();
  }

  /** A payment the administrator recorded for an order. */
  public UUID payment(UUID order, long amountUzs, UUID admin) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            INSERT INTO order_payments (id, operation_id, order_id, customer_id, amount_uzs, method,
              actor_id)
            SELECT ?, ?, id, customer_id, ?, 'CASH', ? FROM orders WHERE id = ?
            """)
        .params(id, UUID.randomUUID(), amountUzs, admin, order)
        .update();
    return id;
  }

  /**
   * A later correction of what a payment of a customer's order really was, with the entry in the
   * customer's ledger that the database requires with it.
   */
  public void correction(UUID payment, int revision, long amountUzs, UUID admin) {
    UUID operation = UUID.randomUUID();
    UUID adjustment = UUID.randomUUID();
    jdbc.sql(
            """
            INSERT INTO customer_ledger (id, operation_id, customer_id, order_id, kind, amount_uzs,
              actor_id, reason, sequence)
            SELECT ?, ?, p.customer_id, p.order_id, 'ADJUSTMENT',
              coalesce((SELECT c.amount_uzs FROM payment_corrections c WHERE c.payment_id = p.id
                        ORDER BY c.revision DESC LIMIT 1), p.amount_uzs) - ?,
              ?, 'Xato kiritilgan', (SELECT coalesce(max(sequence), 0) + 1 FROM customer_ledger)
            FROM order_payments p WHERE p.id = ?
            """)
        .params(adjustment, operation, amountUzs, admin, payment)
        .update();
    jdbc.sql(
            """
            INSERT INTO payment_corrections (operation_id, payment_id, revision, amount_uzs, method,
              received_at, adjustment_id, actor_id, reason)
            VALUES (?, ?, ?, ?, 'CASH', now(), ?, ?, 'Xato kiritilgan')
            """)
        .params(operation, payment, revision, amountUzs, adjustment, admin)
        .update();
  }

  public final class Row {

    private record Line(UUID product, String sku, String unit, int quantity, long price) {}

    private final List<Line> lines = new ArrayList<>();
    private String origin = "GUEST";
    private UUID customer;
    private UUID creator;
    private UUID creatorEmployee;
    private String status = "NEW";
    private String delivery = "STORE";
    private String contactName = "Aziz";
    private String contactPhone;
    private String address;
    private String note;
    private Instant placedAt = Instant.parse("2026-12-20T08:00:00Z");
    private Instant requestedAt;
    private String workflow = "LEGACY";
    private boolean gathered;

    /** Placed by a customer on the site. */
    public Row byCustomer(UUID customerProfile, UUID customerUser) {
      origin = "CUSTOMER";
      customer = customerProfile;
      creator = customerUser;
      return this;
    }

    /** Placed by the administrator, for a customer or for nobody in particular. */
    public Row byAdministrator(UUID admin, UUID customerProfile) {
      origin = "ADMIN";
      customer = customerProfile;
      creator = admin;
      return this;
    }

    /** Placed by an employee at the counter. */
    public Row byEmployee(UUID employeeProfile, UUID employeeUser) {
      origin = "EMPLOYEE";
      creatorEmployee = employeeProfile;
      creator = employeeUser;
      return this;
    }

    public Row status(String status) {
      this.status = status;
      return this;
    }

    public Row withDriver(String phone, String address) {
      delivery = "DRIVER";
      contactPhone = phone;
      this.address = address;
      return this;
    }

    public Row contact(String name, String phone) {
      contactName = name;
      contactPhone = phone;
      return this;
    }

    public Row note(String note) {
      this.note = note;
      return this;
    }

    public Row placedAt(String moment) {
      placedAt = Instant.parse(moment);
      return this;
    }

    public Row requestedAt(String moment) {
      requestedAt = Instant.parse(moment);
      return this;
    }

    /** An order whose goods are taken from stock records, which this system does not keep. */
    public Row ofTheStockWorkflow() {
      workflow = "V5";
      return this;
    }

    /** A line of a product packed in blocks: {@code BOX} or {@code BLOCK}. */
    public Row line(UUID product, String sku, String unit, int quantity, long priceUzs) {
      lines.add(new Line(product, sku, unit, quantity, priceUzs));
      return this;
    }

    /** Every line fully gathered from the shop's own shelves. */
    public Row gathered() {
      gathered = true;
      return this;
    }

    public UUID create() {
      UUID id = UUID.randomUUID();
      long total = lines.stream().mapToLong(line -> line.price() * line.quantity()).sum();
      Timestamp at = Timestamp.from(placedAt);
      jdbc.sql(
              """
              INSERT INTO orders (id, number, public_token_hash, origin, customer_id,
                created_by_employee_id, created_by_id, contact_name, contact_phone,
                delivery_method, delivery_address, note, status, total_uzs, created_at, updated_at,
                inventory_workflow, requested_at)
              VALUES (?, ?, ?, ?::"OrderOrigin", ?, ?, ?, ?, ?, ?::"DeliveryMethod", ?, ?,
                ?::"OrderStatus", ?, ?, ?, ?, ?)
              """)
          .params(
              id,
              "OBO-" + id.toString().replace("-", "").toUpperCase(Locale.ROOT),
              UUID.randomUUID().toString().replace("-", "").repeat(2),
              origin,
              customer,
              creatorEmployee,
              creator,
              contactName,
              contactPhone,
              delivery,
              address,
              note,
              status,
              Math.max(total, 1),
              at,
              at,
              workflow,
              requestedAt == null ? null : Timestamp.from(requestedAt))
          .update();
      if (lines.isEmpty()) {
        return id;
      }
      jdbc.sql(
              "INSERT INTO order_revisions (order_id, revision, total_uzs, created_at)"
                  + " VALUES (?, 1, ?, ?)")
          .params(id, total, at)
          .update();
      int position = 0;
      for (Line line : lines) {
        position++;
        jdbc.sql(
                """
                INSERT INTO order_items (order_id, revision, position, product_id, sku_snapshot,
                  name_ru_snapshot, name_uz_snapshot, pack_type_snapshot, pieces_per_box_snapshot,
                  blocks_per_box_snapshot, pieces_per_block_snapshot, unit, quantity,
                  unit_price_uzs, line_total_uzs, fulfilled_quantity, fulfillment_source,
                  created_at)
                VALUES (?, 1, ?, ?, ?, ?, ?, 'A', 720, 12, 60, ?::"SaleUnit", ?, ?, ?, ?,
                  ?::"FulfillmentSource", ?)
                """)
            .params(
                id,
                position,
                line.product(),
                line.sku(),
                "Товар " + line.sku(),
                "Mahsulot " + line.sku(),
                line.unit(),
                line.quantity(),
                line.price(),
                line.price() * line.quantity(),
                gathered ? line.quantity() : 0,
                gathered ? "STORE" : null,
                at)
            .update();
      }
      jdbc.sql(
              """
              INSERT INTO order_events (order_id, actor_id, action, to_status, revision,
                created_at)
              VALUES (?, ?, 'ORDER_CREATED', 'NEW', 1, ?)
              """)
          .params(id, creator, at)
          .update();
      return id;
    }
  }
}
