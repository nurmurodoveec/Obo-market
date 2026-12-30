package uz.obo.platform.payment.infrastructure;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.page.PageResult;
import uz.obo.platform.payment.domain.Finance;
import uz.obo.platform.payment.domain.FinanceRecords;

@Repository
class JdbcFinanceRecords implements FinanceRecords {

  /** A moment as JavaScript writes it: UTC, to the millisecond. */
  private static final java.time.format.DateTimeFormatter ISO_MILLIS =
      java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS'Z'")
          .withZone(java.time.ZoneOffset.UTC);

  /** A recorded operation is answered the same way for as long as the records are kept. */
  private static final Duration REMEMBERED_FOR = Duration.ofDays(36_500);

  private static final String CUSTOMER =
      "SELECT c.id, c.display_name, u.phone, c.finance_version"
          + " FROM customers c JOIN users u ON u.id = c.user_id";

  private static final String PAYMENT =
      """
      SELECT p.id, p.operation_id, p.order_id, p.amount_uzs, p.method::text AS method,
        p.received_at, p.created_at, p.actor_id, a.login AS actor_login
      FROM order_payments p JOIN users a ON a.id = p.actor_id
      """;

  private final JdbcClient jdbc;

  JdbcFinanceRecords(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public void lockOperation(String name) {
    jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:name, 0))::text")
        .param("name", name)
        .query(String.class)
        .single();
  }

  @Override
  public Optional<Finance.Remembered> remembered(String scope, String key) {
    return jdbc.sql(
            """
            SELECT request_hash, status = 'COMPLETED' AS completed,
              response ->> 'operationId' AS operation_id, response ->> 'kind' AS kind,
              response ->> 'customerId' AS customer_id, response ->> 'orderId' AS order_id,
              response ->> 'paymentId' AS payment_id, response ->> 'correctionId' AS correction_id
            FROM idempotency_records WHERE scope = :scope AND key = :key
            """)
        .param("scope", scope)
        .param("key", key)
        .query((row, index) -> {
          boolean completed = row.getBoolean("completed");
          return new Finance.Remembered(
              row.getString("request_hash"),
              completed,
              completed
                  ? new Finance.Receipt(
                      UUID.fromString(row.getString("operation_id")),
                      Finance.OperationKind.valueOf(row.getString("kind")),
                      id(row.getString("customer_id")),
                      id(row.getString("order_id")),
                      id(row.getString("payment_id")),
                      id(row.getString("correction_id")))
                  : null);
        })
        .optional();
  }

  @Override
  public void remember(
      String scope,
      String key,
      String requestHash,
      UUID actorId,
      Finance.Receipt receipt,
      Instant now) {
    jdbc.sql(
            """
            INSERT INTO idempotency_records (scope, key, request_hash, actor_id, status,
              response_code, response, created_at, updated_at, expires_at)
            VALUES (:scope, :key, :requestHash, :actorId, 'COMPLETED', 200,
              jsonb_build_object('operationId', CAST(:operation AS text), 'kind',
                CAST(:kind AS text), 'customerId', CAST(:customer AS text), 'orderId',
                CAST(:order AS text), 'paymentId', CAST(:payment AS text), 'correctionId',
                CAST(:correction AS text)),
              :now, :now, :expiresAt)
            """)
        .param("scope", scope)
        .param("key", key)
        .param("requestHash", requestHash)
        .param("actorId", actorId)
        .param("operation", receipt.operationId().toString())
        .param("kind", receipt.kind().name())
        .param("customer", text(receipt.customerId()), Types.VARCHAR)
        .param("order", text(receipt.orderId()), Types.VARCHAR)
        .param("payment", text(receipt.paymentId()), Types.VARCHAR)
        .param("correction", text(receipt.correctionId()), Types.VARCHAR)
        .param("now", Timestamp.from(now))
        .param("expiresAt", Timestamp.from(now.plus(REMEMBERED_FOR)))
        .update();
  }

  @Override
  public PageResult<Finance.CustomerBalance> customers(Optional<String> search, PageQuery page) {
    String where =
        search.isEmpty()
            ? ""
            : " WHERE c.display_name ILIKE :pattern ESCAPE '\\' OR u.phone LIKE :pattern ESCAPE '\\'";
    Map<String, Object> params = new HashMap<>();
    search.ifPresent(text -> params.put("pattern", "%" + literally(text) + "%"));
    long total =
        jdbc.sql("SELECT count(*) FROM customers c JOIN users u ON u.id = c.user_id" + where)
            .params(params)
            .query(Long.class)
            .single();
    List<Finance.CustomerBalance> items =
        jdbc.sql(
                """
                SELECT c.id, c.display_name, u.phone, c.finance_version,
                  (SELECT coalesce(sum(l.amount_uzs::numeric), 0)
                   FROM customer_ledger l WHERE l.customer_id = c.id) AS balance
                FROM customers c JOIN users u ON u.id = c.user_id
                """
                    + where
                    + " ORDER BY c.display_name, c.id LIMIT :limit OFFSET :offset")
            .params(params)
            .param("limit", page.limit())
            .param("offset", page.offset())
            .query((row, index) ->
                new Finance.CustomerBalance(
                    customer(row), row.getBigDecimal("balance").toBigIntegerExact()))
            .list();
    return new PageResult<>(items, total);
  }

  @Override
  public Optional<Finance.Customer> customer(UUID id) {
    return jdbc.sql(CUSTOMER + " WHERE c.id = :id")
        .param("id", id)
        .query((row, index) -> customer(row))
        .optional();
  }

  @Override
  public Optional<Finance.Customer> lockCustomer(UUID id) {
    jdbc.sql("SELECT id FROM customers WHERE id = :id FOR UPDATE")
        .param("id", id)
        .query(UUID.class)
        .optional();
    return customer(id);
  }

  @Override
  public BigInteger balance(UUID customerId) {
    return jdbc.sql(
            "SELECT coalesce(sum(amount_uzs::numeric), 0) FROM customer_ledger"
                + " WHERE customer_id = :id")
        .param("id", customerId)
        .query(BigDecimal.class)
        .single()
        .toBigIntegerExact();
  }

  @Override
  public boolean openingRecorded(UUID customerId) {
    return jdbc.sql(
            "SELECT EXISTS (SELECT 1 FROM customer_ledger"
                + " WHERE customer_id = :id AND kind = 'OPENING')")
        .param("id", customerId)
        .query(Boolean.class)
        .single();
  }

  @Override
  public PageResult<Finance.LedgerEntry> ledger(
      UUID customerId, Optional<Instant> from, Optional<Instant> to, PageQuery page) {
    Map<String, Object> params = new HashMap<>();
    params.put("id", customerId);
    String within = within("m.created_at", from, to, params);
    long total =
        jdbc.sql("SELECT count(*) FROM customer_ledger m WHERE m.customer_id = :id" + within)
            .params(params)
            .query(Long.class)
            .single();
    // The balance is counted over the whole account before the part asked for is cut out of it.
    List<Finance.LedgerEntry> items =
        jdbc.sql(
                """
                WITH movements AS (
                  SELECT l.*, sum(l.amount_uzs::numeric)
                    OVER (ORDER BY l.sequence ROWS UNBOUNDED PRECEDING) AS balance
                  FROM customer_ledger l WHERE l.customer_id = :id)
                SELECT m.id, m.sequence, m.operation_id, m.kind::text AS kind, m.amount_uzs,
                  m.balance, m.created_at, m.reason, m.actor_id, a.login AS actor_login,
                  m.order_id, o.number AS order_number, m.payment_id
                FROM movements m JOIN users a ON a.id = m.actor_id
                  LEFT JOIN orders o ON o.id = m.order_id
                WHERE TRUE
                """
                    + within
                    + " ORDER BY m.sequence LIMIT :limit OFFSET :offset")
            .params(params)
            .param("limit", page.limit())
            .param("offset", page.offset())
            .query((row, index) -> {
              UUID order = row.getObject("order_id", UUID.class);
              return new Finance.LedgerEntry(
                  row.getObject("id", UUID.class),
                  row.getLong("sequence"),
                  row.getObject("operation_id", UUID.class),
                  row.getString("kind"),
                  row.getLong("amount_uzs"),
                  row.getBigDecimal("balance").toBigIntegerExact(),
                  row.getTimestamp("created_at").toInstant(),
                  row.getString("reason"),
                  actor(row),
                  order == null
                      ? null
                      : new Finance.OrderReference(order, row.getString("order_number")),
                  row.getObject("payment_id", UUID.class));
            })
            .list();
    return new PageResult<>(items, total);
  }

  @Override
  public PageResult<Finance.Payment> payments(
      UUID customerId, Optional<Instant> from, Optional<Instant> to, PageQuery page) {
    Map<String, Object> params = new HashMap<>();
    params.put("id", customerId);
    String where = " WHERE p.customer_id = :id" + within("p.created_at", from, to, params);
    long total =
        jdbc.sql("SELECT count(*) FROM order_payments p" + where)
            .params(params)
            .query(Long.class)
            .single();
    List<Finance.Payment> items =
        corrected(
            jdbc.sql(PAYMENT + where + " ORDER BY p.created_at, p.id LIMIT :limit OFFSET :offset")
                .params(params)
                .param("limit", page.limit())
                .param("offset", page.offset())
                .query((row, index) -> payment(row))
                .list());
    return new PageResult<>(items, total);
  }

  @Override
  public Optional<Finance.OrderFinance> order(UUID orderId) {
    List<Finance.Payment> payments =
        corrected(
            jdbc.sql(PAYMENT + " WHERE p.order_id = :id ORDER BY p.created_at, p.id")
                .param("id", orderId)
                .query((row, index) -> payment(row))
                .list());
    return jdbc.sql(
            """
            SELECT o.id, o.number, o.status::text AS status, o.version, o.current_revision,
              o.total_uzs, o.customer_id, c.finance_version,
              s.id AS settlement_id, s.mode, s.revision, s.total_uzs AS settled_total_uzs,
              s.initial_paid_uzs, s.created_at AS settled_at, s.actor_id, a.login AS actor_login
            FROM orders o LEFT JOIN customers c ON c.id = o.customer_id
              LEFT JOIN order_settlements s ON s.order_id = o.id
              LEFT JOIN users a ON a.id = s.actor_id
            WHERE o.id = :id
            """)
        .param("id", orderId)
        .query((row, index) -> {
          UUID settlement = row.getObject("settlement_id", UUID.class);
          return new Finance.OrderFinance(
              row.getObject("id", UUID.class),
              row.getString("number"),
              row.getString("status"),
              row.getInt("version"),
              row.getInt("current_revision"),
              row.getLong("total_uzs"),
              row.getObject("customer_id", UUID.class),
              (Integer) row.getObject("finance_version"),
              settlement == null
                  ? null
                  : new Finance.Settlement(
                      settlement,
                      Finance.SettlementMode.valueOf(row.getString("mode")),
                      row.getInt("revision"),
                      row.getLong("settled_total_uzs"),
                      row.getLong("initial_paid_uzs"),
                      row.getTimestamp("settled_at").toInstant(),
                      actor(row)),
              payments);
        })
        .optional();
  }

  @Override
  public Optional<Optional<UUID>> orderCustomer(UUID orderId) {
    return jdbc.sql("SELECT customer_id FROM orders WHERE id = :id")
        .param("id", orderId)
        .query((row, index) -> Optional.ofNullable(row.getObject("customer_id", UUID.class)))
        .optional();
  }

  @Override
  public Optional<Finance.OrderToSettle> lockOrder(UUID orderId) {
    jdbc.sql("SELECT id FROM orders WHERE id = :id FOR UPDATE")
        .param("id", orderId)
        .query(UUID.class)
        .optional();
    return jdbc.sql(
            """
            SELECT o.id, o.version, o.current_revision, o.status::text AS status,
              o.inventory_workflow::text = 'V5' AS stock_workflow, o.total_uzs, o.customer_id,
              EXISTS (SELECT 1 FROM order_settlements s WHERE s.order_id = o.id) AS settled
            FROM orders o WHERE o.id = :id
            """)
        .param("id", orderId)
        .query((row, index) ->
            new Finance.OrderToSettle(
                row.getObject("id", UUID.class),
                row.getInt("version"),
                row.getInt("current_revision"),
                row.getString("status"),
                row.getBoolean("stock_workflow"),
                row.getLong("total_uzs"),
                row.getObject("customer_id", UUID.class),
                row.getBoolean("settled")))
        .optional();
  }

  @Override
  public boolean hasFinancialRecords(UUID orderId) {
    return jdbc.sql(
            """
            SELECT EXISTS (SELECT 1 FROM order_payments WHERE order_id = :id)
              OR EXISTS (SELECT 1 FROM customer_ledger WHERE order_id = :id)
            """)
        .param("id", orderId)
        .query(Boolean.class)
        .single();
  }

  @Override
  public Optional<UUID> settle(Finance.NewSettlement settlement) {
    Finance.OrderToSettle order = settlement.order();
    Timestamp now = Timestamp.from(settlement.now());
    UUID payment = null;
    if (settlement.paidUzs() > 0) {
      payment =
          jdbc.sql(
                  """
                  INSERT INTO order_payments (operation_id, order_id, customer_id, amount_uzs,
                    method, received_at, actor_id, actor_role, created_at)
                  VALUES (:operation, :order, :customer, :amount,
                    CAST(:method AS "PaymentMethod"), :receivedAt, :actor, 'ADMIN', :now)
                  RETURNING id
                  """)
              .param("operation", settlement.operationId())
              .param("order", order.id())
              .param("customer", order.customerId(), Types.OTHER)
              .param("amount", settlement.paidUzs())
              .param("method", settlement.method().name())
              .param("receivedAt", Timestamp.from(settlement.receivedAt()))
              .param("actor", settlement.actorId())
              .param("now", now)
              .query(UUID.class)
              .single();
    }
    UUID charge = null;
    if (settlement.chargedUzs() > 0) {
      charge =
          jdbc.sql(
                  """
                  INSERT INTO customer_ledger (operation_id, customer_id, order_id, kind,
                    amount_uzs, actor_id, actor_role, created_at)
                  VALUES (:operation, :customer, :order, 'CHARGE', :amount, :actor, 'ADMIN', :now)
                  RETURNING id
                  """)
              .param("operation", settlement.operationId())
              .param("customer", order.customerId())
              .param("order", order.id())
              .param("amount", settlement.chargedUzs())
              .param("actor", settlement.actorId())
              .param("now", now)
              .query(UUID.class)
              .single();
    }
    jdbc.sql(
            """
            INSERT INTO order_settlements (operation_id, order_id, revision, mode, total_uzs,
              initial_paid_uzs, payment_id, charge_id, actor_id, actor_role, created_at)
            VALUES (:operation, :order, :revision, :mode, :total, :paid, :payment, :charge,
              :actor, 'ADMIN', :now)
            """)
        .param("operation", settlement.operationId())
        .param("order", order.id())
        .param("revision", order.currentRevision())
        .param("mode", settlement.mode().name())
        .param("total", order.totalUzs())
        .param("paid", settlement.paidUzs())
        .param("payment", payment, Types.OTHER)
        .param("charge", charge, Types.OTHER)
        .param("actor", settlement.actorId())
        .param("now", now)
        .update();
    jdbc.sql("UPDATE orders SET version = version + 1, updated_at = :now WHERE id = :id")
        .param("now", now)
        .param("id", order.id())
        .update();
    if (order.customerId() != null) {
      jdbc.sql("UPDATE customers SET finance_version = finance_version + 1 WHERE id = :id")
          .param("id", order.customerId())
          .update();
    }
    jdbc.sql(
            """
            INSERT INTO audit_log (actor_id, actor_role, action, entity_type, entity_id, after,
              request_id, created_at)
            VALUES (:actor, 'ADMIN', 'ORDER_SETTLED', 'Order', :entity,
              jsonb_build_object('revision', CAST(:revision AS integer), 'totalUzs',
                CAST(:total AS text), 'mode', CAST(:mode AS text), 'paidUzs',
                CAST(:paid AS text), 'chargedUzs', CAST(:charged AS text)),
              :request, :now)
            """)
        .param("actor", settlement.actorId())
        .param("entity", order.id().toString())
        .param("revision", order.currentRevision())
        .param("total", Long.toString(order.totalUzs()))
        .param("mode", settlement.mode().name())
        .param("paid", Long.toString(settlement.paidUzs()))
        .param("charged", Long.toString(settlement.chargedUzs()))
        .param("request", settlement.operationId().toString())
        .param("now", now)
        .update();
    return Optional.ofNullable(payment);
  }

  @Override
  public BigInteger paidFor(UUID orderId) {
    return jdbc.sql(
            """
            SELECT coalesce(sum(coalesce(
              (SELECT x.amount_uzs FROM payment_corrections x WHERE x.payment_id = p.id
               ORDER BY x.revision DESC LIMIT 1), p.amount_uzs)::numeric), 0)
            FROM order_payments p WHERE p.order_id = :id
            """)
        .param("id", orderId)
        .query(BigDecimal.class)
        .single()
        .toBigIntegerExact();
  }

  @Override
  public void move(Finance.NewMovement movement) {
    Timestamp now = Timestamp.from(movement.now());
    jdbc.sql(
            """
            INSERT INTO customer_ledger (operation_id, customer_id, kind, amount_uzs, actor_id,
              actor_role, reason, created_at)
            VALUES (:operation, :customer, CAST(:kind AS "LedgerKind"), :amount, :actor, 'ADMIN',
              :reason, :now)
            """)
        .param("operation", movement.operationId())
        .param("customer", movement.customerId())
        .param("kind", movement.kind().name())
        .param("amount", movement.amountUzs())
        .param("actor", movement.actorId())
        .param("reason", movement.reason())
        .param("now", now)
        .update();
    nextVersion(movement.customerId());
    BigInteger after = movement.balanceBefore().add(BigInteger.valueOf(movement.amountUzs()));
    jdbc.sql(
            """
            INSERT INTO audit_log (actor_id, actor_role, action, entity_type, entity_id, before,
              after, reason, request_id, created_at)
            VALUES (:actor, 'ADMIN', :action, 'Customer', :entity,
              jsonb_build_object('balanceUzs', CAST(:before AS text)),
              jsonb_build_object('balanceUzs', CAST(:after AS text), 'amountUzs',
                CAST(:amount AS text)),
              :reason, :request, :now)
            """)
        .param("actor", movement.actorId())
        .param("action", "FINANCE_" + movement.kind().name())
        .param("entity", movement.customerId().toString())
        .param("before", movement.balanceBefore().toString())
        .param("after", after.toString())
        .param("amount", Long.toString(movement.amountUzs()))
        .param("reason", movement.reason())
        .param("request", movement.operationId().toString())
        .param("now", now)
        .update();
  }

  @Override
  public UUID pay(Finance.NewPayment payment) {
    Timestamp now = Timestamp.from(payment.now());
    UUID id =
        jdbc.sql(
                """
                INSERT INTO order_payments (operation_id, customer_id, order_id, amount_uzs,
                  method, received_at, actor_id, actor_role, note, created_at)
                VALUES (:operation, :customer, :order, :amount, CAST(:method AS "PaymentMethod"),
                  :receivedAt, :actor, 'ADMIN', :reason, :now)
                RETURNING id
                """)
            .param("operation", payment.operationId())
            .param("customer", payment.customerId())
            .param("order", payment.orderId(), Types.OTHER)
            .param("amount", payment.amountUzs())
            .param("method", payment.method().name())
            .param("receivedAt", Timestamp.from(payment.receivedAt()))
            .param("actor", payment.actorId())
            .param("reason", payment.reason(), Types.VARCHAR)
            .param("now", now)
            .query(UUID.class)
            .single();
    jdbc.sql(
            """
            INSERT INTO customer_ledger (operation_id, customer_id, order_id, payment_id, kind,
              amount_uzs, actor_id, actor_role, reason, created_at)
            VALUES (:operation, :customer, :order, :payment, 'PAYMENT', :amount, :actor, 'ADMIN',
              :reason, :now)
            """)
        .param("operation", payment.operationId())
        .param("customer", payment.customerId())
        .param("order", payment.orderId(), Types.OTHER)
        .param("payment", id)
        .param("amount", -payment.amountUzs())
        .param("actor", payment.actorId())
        .param("reason", payment.reason(), Types.VARCHAR)
        .param("now", now)
        .update();
    nextVersion(payment.customerId());
    if (payment.orderId() != null) {
      nextOrderVersion(payment.orderId(), now);
    }
    BigInteger after = payment.balanceBefore().subtract(BigInteger.valueOf(payment.amountUzs()));
    jdbc.sql(
            """
            INSERT INTO audit_log (actor_id, actor_role, action, entity_type, entity_id, before,
              after, reason, request_id, created_at)
            VALUES (:actor, 'ADMIN', 'FINANCE_PAYMENT', 'Customer', :entity,
              jsonb_build_object('balanceUzs', CAST(:before AS text)),
              jsonb_build_object('balanceUzs', CAST(:after AS text), 'amountUzs',
                CAST(:amount AS text), 'paymentId', CAST(:payment AS text)),
              :reason, :request, :now)
            """)
        .param("actor", payment.actorId())
        .param("entity", payment.customerId().toString())
        .param("before", payment.balanceBefore().toString())
        .param("after", after.toString())
        .param("amount", Long.toString(payment.amountUzs()))
        .param("payment", id.toString())
        .param("reason", payment.reason(), Types.VARCHAR)
        .param("request", payment.operationId().toString())
        .param("now", now)
        .update();
    return id;
  }

  @Override
  public Optional<Finance.PaymentOwner> paymentOwner(UUID paymentId) {
    return jdbc.sql("SELECT customer_id, order_id FROM order_payments WHERE id = :id")
        .param("id", paymentId)
        .query((row, index) ->
            new Finance.PaymentOwner(
                row.getObject("customer_id", UUID.class), row.getObject("order_id", UUID.class)))
        .optional();
  }

  @Override
  public Finance.PaymentToCorrect lockPayment(UUID paymentId) {
    jdbc.sql("SELECT id FROM order_payments WHERE id = :id FOR UPDATE")
        .param("id", paymentId)
        .query(UUID.class)
        .single();
    return jdbc.sql(
            """
            SELECT p.id, p.customer_id, p.order_id, coalesce(x.revision, 0) AS revision,
              coalesce(x.amount_uzs, p.amount_uzs) AS amount_uzs,
              coalesce(x.method, p.method)::text AS method,
              CASE WHEN x.id IS NULL THEN p.received_at ELSE x.received_at END AS received_at
            FROM order_payments p
            LEFT JOIN LATERAL (SELECT * FROM payment_corrections c WHERE c.payment_id = p.id
              ORDER BY c.revision DESC LIMIT 1) x ON TRUE
            WHERE p.id = :id
            """)
        .param("id", paymentId)
        .query((row, index) -> {
          Timestamp received = row.getTimestamp("received_at");
          return new Finance.PaymentToCorrect(
              row.getObject("id", UUID.class),
              row.getObject("customer_id", UUID.class),
              row.getObject("order_id", UUID.class),
              row.getInt("revision"),
              row.getLong("amount_uzs"),
              Finance.PaymentMethod.valueOf(row.getString("method")),
              received == null ? null : received.toInstant());
        })
        .single();
  }

  @Override
  public UUID correct(Finance.NewCorrection correction) {
    Finance.PaymentToCorrect payment = correction.payment();
    Timestamp now = Timestamp.from(correction.now());
    UUID adjustment = null;
    if (payment.customerId() != null && correction.movementUzs() != 0) {
      adjustment =
          jdbc.sql(
                  """
                  INSERT INTO customer_ledger (operation_id, customer_id, order_id, kind,
                    amount_uzs, actor_id, actor_role, reason, created_at)
                  VALUES (:operation, :customer, :order, 'ADJUSTMENT', :amount, :actor, 'ADMIN',
                    :reason, :now)
                  RETURNING id
                  """)
              .param("operation", correction.operationId())
              .param("customer", payment.customerId())
              .param("order", payment.orderId(), Types.OTHER)
              .param("amount", correction.movementUzs())
              .param("actor", correction.actorId())
              .param("reason", correction.reason())
              .param("now", now)
              .query(UUID.class)
              .single();
    }
    UUID id =
        jdbc.sql(
                """
                INSERT INTO payment_corrections (operation_id, payment_id, revision, amount_uzs,
                  method, received_at, adjustment_id, actor_id, actor_role, reason, created_at)
                VALUES (:operation, :payment, :revision, :amount,
                  CAST(:method AS "PaymentMethod"), :receivedAt, :adjustment, :actor, 'ADMIN',
                  :reason, :now)
                RETURNING id
                """)
            .param("operation", correction.operationId())
            .param("payment", payment.id())
            .param("revision", payment.revision() + 1)
            .param("amount", correction.amountUzs())
            .param("method", correction.method().name())
            .param("receivedAt", Timestamp.from(correction.receivedAt()))
            .param("adjustment", adjustment, Types.OTHER)
            .param("actor", correction.actorId())
            .param("reason", correction.reason())
            .param("now", now)
            .query(UUID.class)
            .single();
    if (payment.customerId() != null) {
      nextVersion(payment.customerId());
    }
    if (payment.orderId() != null) {
      nextOrderVersion(payment.orderId(), now);
    }
    BigInteger before = correction.balanceBefore();
    jdbc.sql(
            """
            INSERT INTO audit_log (actor_id, actor_role, action, entity_type, entity_id, before,
              after, reason, request_id, created_at)
            VALUES (:actor, 'ADMIN', 'FINANCE_PAYMENT_CORRECTED', 'OrderPayment', :entity,
              jsonb_strip_nulls(jsonb_build_object('amountUzs', CAST(:previous AS text),
                'balanceUzs', CAST(:before AS text))),
              jsonb_strip_nulls(jsonb_build_object('amountUzs', CAST(:amount AS text), 'method',
                CAST(:method AS text), 'receivedAt', CAST(:receivedAt AS text), 'correctionId',
                CAST(:correction AS text), 'balanceUzs', CAST(:after AS text))),
              :reason, :request, :now)
            """)
        .param("actor", correction.actorId())
        .param("entity", payment.id().toString())
        .param("previous", Long.toString(payment.amountUzs()))
        .param("before", before == null ? null : before.toString(), Types.VARCHAR)
        .param("amount", Long.toString(correction.amountUzs()))
        .param("method", correction.method().name())
        .param("receivedAt", ISO_MILLIS.format(correction.receivedAt()))
        .param("correction", id.toString())
        .param(
            "after",
            before == null
                ? null
                : before.add(BigInteger.valueOf(correction.movementUzs())).toString(),
            Types.VARCHAR)
        .param("reason", correction.reason())
        .param("request", correction.operationId().toString())
        .param("now", now)
        .update();
    return id;
  }

  private void nextVersion(UUID customerId) {
    jdbc.sql("UPDATE customers SET finance_version = finance_version + 1 WHERE id = :id")
        .param("id", customerId)
        .update();
  }

  private void nextOrderVersion(UUID orderId, Timestamp now) {
    jdbc.sql("UPDATE orders SET version = version + 1, updated_at = :now WHERE id = :id")
        .param("now", now)
        .param("id", orderId)
        .update();
  }

  /** The payments with their corrections, newest correction first. */
  private List<Finance.Payment> corrected(List<Finance.Payment> payments) {
    if (payments.isEmpty()) {
      return payments;
    }
    Map<UUID, List<Finance.PaymentCorrection>> corrections = new HashMap<>();
    jdbc.sql(
            """
            SELECT x.payment_id, x.id, x.revision, x.amount_uzs, x.method::text AS method,
              x.received_at, x.reason, x.created_at, x.actor_id, a.login AS actor_login
            FROM payment_corrections x JOIN users a ON a.id = x.actor_id
            WHERE x.payment_id IN (:payments) ORDER BY x.revision DESC
            """)
        .param("payments", payments.stream().map(Finance.Payment::id).toList())
        .query((row, index) -> {
          corrections
              .computeIfAbsent(row.getObject("payment_id", UUID.class), id -> new ArrayList<>())
              .add(
                  new Finance.PaymentCorrection(
                      row.getObject("id", UUID.class),
                      row.getInt("revision"),
                      row.getLong("amount_uzs"),
                      Finance.PaymentMethod.valueOf(row.getString("method")),
                      row.getTimestamp("received_at").toInstant(),
                      row.getString("reason"),
                      row.getTimestamp("created_at").toInstant(),
                      actor(row)));
          return index;
        })
        .list();
    return payments.stream()
        .map(payment ->
            new Finance.Payment(
                payment.id(),
                payment.operationId(),
                payment.orderId(),
                payment.amountUzs(),
                payment.method(),
                payment.receivedAt(),
                payment.recordedAt(),
                payment.actor(),
                corrections.getOrDefault(payment.id(), List.of())))
        .toList();
  }

  private static Finance.Payment payment(ResultSet row) throws SQLException {
    Timestamp received = row.getTimestamp("received_at");
    return new Finance.Payment(
        row.getObject("id", UUID.class),
        row.getObject("operation_id", UUID.class),
        row.getObject("order_id", UUID.class),
        row.getLong("amount_uzs"),
        Finance.PaymentMethod.valueOf(row.getString("method")),
        received == null ? null : received.toInstant(),
        row.getTimestamp("created_at").toInstant(),
        actor(row),
        List.of());
  }

  private static Finance.Customer customer(ResultSet row) throws SQLException {
    return new Finance.Customer(
        row.getObject("id", UUID.class),
        row.getString("display_name"),
        row.getString("phone"),
        row.getInt("finance_version"));
  }

  private static Finance.Actor actor(ResultSet row) throws SQLException {
    return new Finance.Actor(row.getObject("actor_id", UUID.class), row.getString("actor_login"));
  }

  /** The bounds on when something was recorded, as SQL; their values go into {@code params}. */
  private static String within(
      String column, Optional<Instant> from, Optional<Instant> to, Map<String, Object> params) {
    StringBuilder sql = new StringBuilder();
    from.ifPresent(moment -> {
      sql.append(" AND ").append(column).append(" >= :from");
      params.put("from", Timestamp.from(moment));
    });
    to.ifPresent(moment -> {
      sql.append(" AND ").append(column).append(" < :to");
      params.put("to", Timestamp.from(moment));
    });
    return sql.toString();
  }

  /** The text as a pattern that matches only itself. */
  private static String literally(String text) {
    return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }

  private static UUID id(String text) {
    return text == null ? null : UUID.fromString(text);
  }

  private static String text(UUID id) {
    return id == null ? null : id.toString();
  }
}
