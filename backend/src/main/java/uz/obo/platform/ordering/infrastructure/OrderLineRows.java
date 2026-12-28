package uz.obo.platform.ordering.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;
import uz.obo.platform.common.pack.PackType;
import uz.obo.platform.common.pack.SaleUnit;
import uz.obo.platform.ordering.domain.OrderRecord;

/** A line of an order as {@code order_items i} stores it. */
final class OrderLineRows {

  static final String COLUMNS =
      """
      i.product_id, i.sku_snapshot, i.name_ru_snapshot, i.name_uz_snapshot,
      i.name_en_snapshot, i.name_uzc_snapshot, i.pack_type_snapshot::text AS pack_type,
      i.pieces_per_box_snapshot, i.blocks_per_box_snapshot, i.pieces_per_block_snapshot,
      i.unit::text AS unit, i.quantity, i.unit_price_uzs, i.line_total_uzs,
      i.fulfilled_quantity, i.fulfillment_source::text AS fulfillment_source,
      i.variant_id, i.variant_kind_snapshot, i.variant_name_ru_snapshot,
      i.variant_name_uz_snapshot, i.variant_name_uzc_snapshot, i.variant_name_en_snapshot
      """;

  private OrderLineRows() {}

  static OrderRecord.Line line(ResultSet row) throws SQLException {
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
  }
}
