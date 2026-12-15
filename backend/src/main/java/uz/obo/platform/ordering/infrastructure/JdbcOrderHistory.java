package uz.obo.platform.ordering.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.common.pack.PackType;
import uz.obo.platform.common.pack.SaleUnit;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.page.PageResult;
import uz.obo.platform.ordering.domain.DeliveryMethod;
import uz.obo.platform.ordering.domain.OrderHistory;
import uz.obo.platform.ordering.domain.OrderOrigin;
import uz.obo.platform.ordering.domain.OrderReceipt;
import uz.obo.platform.ordering.domain.OrderRecord;
import uz.obo.platform.ordering.domain.OrderStatus;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
class JdbcOrderHistory implements OrderHistory {

  private static final String SUMMARY_COLUMNS =
      """
      id, number, total_uzs, delivery_method::text AS delivery_method, status::text AS status,
      created_at, origin::text AS origin
      """;

  private final JdbcClient jdbc;

  JdbcOrderHistory(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public PageResult<OrderRecord.Summary> list(UUID customerId, PageQuery page) {
    List<OrderRecord.Summary> rows =
        jdbc.sql(
                "SELECT "
                    + SUMMARY_COLUMNS
                    + """
                    FROM orders WHERE customer_id = :customer
                    ORDER BY created_at DESC, id DESC LIMIT :limit OFFSET :offset
                    """)
            .param("customer", customerId)
            .param("limit", page.limit())
            .param("offset", page.offset())
            .query((row, index) -> new OrderRecord.Summary(receipt(row), origin(row)))
            .list();
    long total =
        jdbc.sql("SELECT count(*) FROM orders WHERE customer_id = :customer")
            .param("customer", customerId)
            .query(Long.class)
            .single();
    return new PageResult<>(rows, total);
  }

  @Override
  public Optional<OrderRecord> find(UUID customerId, UUID orderId) {
    return jdbc.sql(
            "SELECT "
                + SUMMARY_COLUMNS
                + """
                , current_revision, inventory_workflow, contact_name, contact_phone, car_number,
                  delivery_address, delivery_details, note, requested_at
                FROM orders WHERE id = :id AND customer_id = :customer
                """)
        .param("id", orderId)
        .param("customer", customerId)
        .query((row, index) -> {
          int revision = row.getInt("current_revision");
          Timestamp requestedAt = row.getTimestamp("requested_at");
          return new OrderRecord(
              receipt(row),
              origin(row),
              revision,
              row.getString("inventory_workflow"),
              new OrderRecord.Delivery(
                  row.getString("contact_name"),
                  row.getString("contact_phone"),
                  row.getString("car_number"),
                  row.getString("delivery_address"),
                  row.getString("delivery_details"),
                  row.getString("note"),
                  requestedAt == null ? null : requestedAt.toInstant()),
              lines(orderId, revision));
        })
        .optional();
  }

  /** The lines of one revision; none when that revision was never written. */
  private List<OrderRecord.Line> lines(UUID orderId, int revision) {
    return jdbc.sql(
            """
            SELECT i.product_id, i.sku_snapshot, i.name_ru_snapshot, i.name_uz_snapshot,
              i.name_en_snapshot, i.name_uzc_snapshot, i.pack_type_snapshot::text AS pack_type,
              i.pieces_per_box_snapshot, i.blocks_per_box_snapshot, i.pieces_per_block_snapshot,
              i.unit::text AS unit, i.quantity, i.unit_price_uzs, i.line_total_uzs,
              i.fulfilled_quantity, i.fulfillment_source::text AS fulfillment_source,
              i.variant_id, i.variant_kind_snapshot, i.variant_name_ru_snapshot,
              i.variant_name_uz_snapshot, i.variant_name_uzc_snapshot, i.variant_name_en_snapshot
            FROM order_items i
            JOIN order_revisions r ON r.order_id = i.order_id AND r.revision = i.revision
            WHERE i.order_id = :order AND i.revision = :revision
            ORDER BY i.position
            """)
        .param("order", orderId)
        .param("revision", revision)
        .query((row, index) -> {
          UUID variantId = row.getObject("variant_id", UUID.class);
          return new OrderRecord.Line(
              row.getObject("product_id", UUID.class),
              row.getString("sku_snapshot"),
              row.getString("name_ru_snapshot"),
              row.getString("name_uz_snapshot"),
              row.getString("name_en_snapshot"),
              row.getString("name_uzc_snapshot"),
              PackType.valueOf(row.getString("pack_type")),
              row.getInt("pieces_per_box_snapshot"),
              (Integer) row.getObject("blocks_per_box_snapshot"),
              (Integer) row.getObject("pieces_per_block_snapshot"),
              SaleUnit.valueOf(row.getString("unit")),
              row.getInt("quantity"),
              row.getLong("unit_price_uzs"),
              row.getLong("line_total_uzs"),
              row.getInt("fulfilled_quantity"),
              row.getString("fulfillment_source"),
              variantId == null
                  ? null
                  : new OrderRecord.Variant(
                      variantId,
                      row.getString("variant_kind_snapshot"),
                      row.getString("variant_name_ru_snapshot"),
                      row.getString("variant_name_uz_snapshot"),
                      row.getString("variant_name_uzc_snapshot"),
                      row.getString("variant_name_en_snapshot")));
        })
        .list();
  }

  @Override
  public boolean isPayable(UUID customerId, UUID orderId) {
    return jdbc.sql(
            """
            SELECT EXISTS (SELECT 1 FROM orders
              WHERE id = :id AND customer_id = :customer AND origin = 'CUSTOMER'
                AND status <> 'CANCELLED')
            """)
        .param("id", orderId)
        .param("customer", customerId)
        .query(Boolean.class)
        .single();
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

  private static OrderOrigin origin(ResultSet row) throws SQLException {
    return OrderOrigin.valueOf(row.getString("origin"));
  }
}
