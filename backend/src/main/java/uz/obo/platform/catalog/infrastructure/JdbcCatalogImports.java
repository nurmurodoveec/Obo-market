package uz.obo.platform.catalog.infrastructure;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;
import uz.obo.platform.catalog.domain.Packaging;
import uz.obo.platform.catalog.domain.PriceList;
import uz.obo.platform.catalog.domain.importing.CatalogImports;
import uz.obo.platform.catalog.domain.importing.ImportResult;
import uz.obo.platform.catalog.domain.importing.ImportRow;
import uz.obo.platform.catalog.domain.importing.PlannedChange;
import uz.obo.platform.catalog.domain.management.CatalogNames;
import uz.obo.platform.catalog.domain.management.PersonalPrice;
import uz.obo.platform.catalog.domain.management.ProductDraft;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.PackType;
import uz.obo.platform.common.pack.SaleUnit;
import uz.obo.platform.common.text.StandardUuid;

/**
 * Reviewed imports in {@code catalog_import_previews}, and the writing of an approved one. A review
 * is stored in the shape the system being replaced stores it in, so that during the migration
 * either system can apply what the other reviewed.
 *
 * <p>An import of two thousand products is a handful of statements, each sent as one batch.
 */
@Repository
class JdbcCatalogImports implements CatalogImports {

  private static final String UPDATE_PRODUCT =
      """
      UPDATE products
      SET category_id = :category, barcode = :barcode, name_ru = :nameRu, name_uz = :nameUz,
          name_uzc = :nameUzc, name_en = :nameEn, allowed_units = CAST(:units AS "SaleUnit"[]),
          pack_type = CAST(:packType AS "PackType"), pieces_per_box = :piecesPerBox,
          blocks_per_box = :blocksPerBox, pieces_per_block = :piecesPerBlock,
          version = version + 1, updated_at = :now
      WHERE id = :id AND version = :version
      """;
  private static final String INSERT_PRODUCT =
      """
      INSERT INTO products (id, sku, barcode, category_id, name_ru, name_uz, name_uzc, name_en,
          description_ru, description_uz, pack_type, pieces_per_box, blocks_per_box,
          pieces_per_block, active, allowed_units, created_at, updated_at)
      VALUES (:id, :sku, :barcode, :category, :nameRu, :nameUz, :nameUzc, :nameEn, NULL, NULL,
          CAST(:packType AS "PackType"), :piecesPerBox, :blocksPerBox, :piecesPerBlock, TRUE,
          CAST(:units AS "SaleUnit"[]), :now, :now)
      """;
  private static final String INSERT_PRICE =
      """
      INSERT INTO product_prices (product_id, pack_type, tier, unit, price_uzs, updated_at)
      VALUES (:product, CAST(:packType AS "PackType"), CAST(:tier AS "PriceTier"),
          CAST(:unit AS "SaleUnit"), :price, :now)
      """;
  private static final String INSERT_AUDIT =
      """
      INSERT INTO audit_log (actor_id, actor_role, action, entity_type, entity_id, before, after,
          created_at)
      VALUES (:actor, 'ADMIN', :action, 'CATALOG', :entity, CAST(:before AS jsonb),
          CAST(:after AS jsonb), :now)
      """;

  /** From this many products on, an import is worth refreshing the tables' statistics for. */
  private static final int LARGE_IMPORT = 100;

  private final JdbcClient jdbc;
  private final NamedParameterJdbcTemplate batches;
  private final JsonMapper json;

  JdbcCatalogImports(JdbcClient jdbc, NamedParameterJdbcTemplate batches, JsonMapper json) {
    this.jdbc = jdbc;
    this.batches = batches;
    this.json = json;
  }

  @Override
  public Set<UUID> categoriesAmong(Collection<UUID> ids) {
    if (ids.isEmpty()) {
      return Set.of();
    }
    return new HashSet<>(
        jdbc.sql("SELECT id FROM categories WHERE id IN (:ids)")
            .param("ids", ids)
            .query(UUID.class)
            .list());
  }

  @Override
  public Map<UUID, List<PersonalPrice>> personalPrices(Collection<UUID> productIds) {
    if (productIds.isEmpty()) {
      return Map.of();
    }
    record Agreed(UUID productId, PersonalPrice price) {}
    return jdbc
        .sql(
            "SELECT product_id, unit, special_price_uzs FROM customer_price_overrides"
                + " WHERE product_id IN (:ids)")
        .param("ids", productIds)
        .query((row, index) ->
            new Agreed(
                row.getObject("product_id", UUID.class),
                new PersonalPrice(
                    SaleUnit.valueOf(row.getString("unit")), row.getLong("special_price_uzs"))))
        .list()
        .stream()
        .collect(
            Collectors.groupingBy(
                Agreed::productId, Collectors.mapping(Agreed::price, Collectors.toList())));
  }

  @Override
  public void keep(NewPreview preview) {
    jdbc.sql(
            """
            INSERT INTO catalog_import_previews (token_hash, actor_user_id, credential_version,
                source_hash, rows_json, created_at, expires_at)
            VALUES (:tokenHash, :actor, :credentialVersion, :sourceHash, CAST(:rows AS jsonb),
                :createdAt, :expiresAt)
            """)
        .param("tokenHash", preview.tokenHash())
        .param("actor", preview.administratorId())
        .param("credentialVersion", preview.credentialVersion())
        .param("sourceHash", preview.sourceHash())
        .param(
            "rows",
            json.writeValueAsString(
                preview.rows().stream().map(JdbcCatalogImports::describe).toList()))
        .param("createdAt", Timestamp.from(preview.createdAt()))
        .param("expiresAt", Timestamp.from(preview.expiresAt()))
        .update();
  }

  @Override
  public Optional<StoredPreview> lock(String tokenHash) {
    return jdbc.sql(
            """
            SELECT id, actor_user_id, credential_version, expires_at,
                CAST(result_json AS text) AS result
            FROM catalog_import_previews
            WHERE token_hash = :tokenHash
            FOR UPDATE
            """)
        .param("tokenHash", tokenHash)
        .query((row, index) ->
            new StoredPreview(
                row.getObject("id", UUID.class),
                row.getObject("actor_user_id", UUID.class),
                row.getInt("credential_version"),
                row.getTimestamp("expires_at").toInstant(),
                Optional.ofNullable(row.getString("result")).map(this::result)))
        .optional();
  }

  @Override
  public List<ImportRow> rows(UUID previewId) {
    String stored =
        jdbc.sql("SELECT CAST(rows_json AS text) FROM catalog_import_previews WHERE id = :id")
            .param("id", previewId)
            .query(String.class)
            .single();
    try {
      List<?> rows = json.readValue(stored, List.class);
      return rows.stream().map(row -> row((Map<?, ?>) row)).toList();
    } catch (RuntimeException notRows) {
      // Written by a newer or an older program than this one, or changed by hand: whatever is
      // wrong with it, it is not something to apply.
      throw new ApplicationException(ErrorCode.INVALID_IMPORT);
    }
  }

  @Override
  public void write(
      List<PlannedChange> changes, UUID previewId, UUID administratorId, Instant now) {
    Timestamp at = Timestamp.from(now);
    List<PlannedChange> updates =
        changes.stream().filter(change -> change.stored().isPresent()).toList();
    List<PlannedChange> creations =
        changes.stream().filter(change -> change.stored().isEmpty()).toList();
    if (!updates.isEmpty()) {
      jdbc.sql("DELETE FROM product_prices WHERE product_id IN (:ids)")
          .param("ids", updates.stream().map(PlannedChange::id).toList())
          .update();
      int[] updated =
          batches.batchUpdate(
              UPDATE_PRODUCT,
              updates.stream()
                  .map(change ->
                      details(change, at)
                          .addValue("version", change.stored().orElseThrow().version()))
                  .toArray(MapSqlParameterSource[]::new));
      if (Arrays.stream(updated).anyMatch(rows -> rows != 1)) {
        throw new ApplicationException(
            ErrorCode.IMPORT_CONFLICT, "Products changed after the preview");
      }
    }
    if (!creations.isEmpty()) {
      batches.batchUpdate(
          INSERT_PRODUCT,
          creations.stream()
              .map(change -> details(change, at).addValue("sku", change.draft().sku()))
              .toArray(MapSqlParameterSource[]::new));
    }
    batches.batchUpdate(
        INSERT_PRICE,
        changes.stream()
            .flatMap(change -> prices(change, at).stream())
            .toArray(MapSqlParameterSource[]::new));
    batches.batchUpdate(
        INSERT_AUDIT,
        changes.stream()
            .map(change -> audit(change, previewId, administratorId, at))
            .toArray(MapSqlParameterSource[]::new));
    if (changes.size() >= LARGE_IMPORT) {
      refreshStatistics();
    }
  }

  /**
   * At commit the database checks the prices of every product this import touched, one row at a
   * time, with whatever plan its connection already has for that check. A connection that last ran
   * it on a small catalog reads the whole price table for each row; after a large import that is
   * thousands of rows read thousands of times (measured: 10 to 23 seconds for two thousand
   * products, against two seconds). Telling the database how large the tables now are makes it plan
   * the check afresh. Without the right to do so the database only warns and nothing changes.
   */
  private void refreshStatistics() {
    jdbc.sql("ANALYZE products").update();
    jdbc.sql("ANALYZE product_prices").update();
  }

  @Override
  public void finish(UUID previewId, ImportResult result, UUID administratorId, Instant now) {
    Map<String, Object> described = new LinkedHashMap<>();
    described.put("created", result.created());
    described.put("updated", result.updated());
    described.put("total", result.total());
    String written = json.writeValueAsString(described);
    jdbc.sql(
            """
            UPDATE catalog_import_previews
            SET applied_at = :now, result_json = CAST(:result AS jsonb)
            WHERE id = :id
            """)
        .param("id", previewId)
        .param("result", written)
        .param("now", Timestamp.from(now))
        .update();
    batches.update(
        INSERT_AUDIT,
        new MapSqlParameterSource()
            .addValue("actor", administratorId)
            .addValue("action", "CATALOG_IMPORT_APPLIED")
            .addValue("entity", previewId.toString())
            .addValue("before", null, Types.VARCHAR)
            .addValue("after", written)
            .addValue("now", Timestamp.from(now)));
  }

  private ImportResult result(String stored) {
    Map<?, ?> result = json.readValue(stored, Map.class);
    return new ImportResult(
        ((Number) result.get("created")).intValue(), ((Number) result.get("updated")).intValue());
  }

  private static MapSqlParameterSource details(PlannedChange change, Timestamp now) {
    ProductDraft draft = change.draft();
    CatalogNames names = change.names();
    Packaging packaging = draft.packaging();
    return new MapSqlParameterSource()
        .addValue("id", change.id())
        .addValue("category", draft.categoryId())
        .addValue("barcode", draft.barcode(), Types.VARCHAR)
        .addValue("nameRu", names.ru())
        .addValue("nameUz", names.uz())
        .addValue("nameUzc", names.uzc(), Types.VARCHAR)
        .addValue("nameEn", names.en(), Types.VARCHAR)
        .addValue(
            "units",
            change.units().stream().map(SaleUnit::name).collect(Collectors.joining(",", "{", "}")))
        .addValue("packType", packaging.type().name())
        .addValue("piecesPerBox", packaging.piecesPerBox())
        .addValue("blocksPerBox", packaging.blocksPerBox(), Types.INTEGER)
        .addValue("piecesPerBlock", packaging.piecesPerBlock(), Types.INTEGER)
        .addValue("now", now);
  }

  private static List<MapSqlParameterSource> prices(PlannedChange change, Timestamp now) {
    List<MapSqlParameterSource> prices = new ArrayList<>();
    for (PriceTier tier : PriceTier.values()) {
      PriceList list =
          tier == PriceTier.RETAIL ? change.draft().retail() : change.draft().wholesale();
      for (SaleUnit unit : SaleUnit.values()) {
        list.of(unit)
            .ifPresent(price ->
                prices.add(
                    new MapSqlParameterSource()
                        .addValue("product", change.id())
                        .addValue("packType", change.draft().packaging().type().name())
                        .addValue("tier", tier.name())
                        .addValue("unit", unit.name())
                        .addValue("price", price.amount())
                        .addValue("now", now)));
      }
    }
    return prices;
  }

  /** One product's line in the audit log, in the shape the system being replaced writes. */
  private MapSqlParameterSource audit(
      PlannedChange change, UUID previewId, UUID administratorId, Timestamp now) {
    Optional<Map<String, Object>> before =
        change
            .stored()
            .map(stored -> {
              Map<String, Object> described = new LinkedHashMap<>();
              described.put("sku", stored.sku());
              described.put("version", stored.version());
              described.put("packType", stored.packType().name());
              described.put("prices", describe(stored.retail(), stored.wholesale()));
              return described;
            });
    Map<String, Object> after = new LinkedHashMap<>();
    after.put("sku", change.draft().sku());
    after.put("version", change.nextVersion());
    after.put("importPreviewId", previewId.toString());
    after.put("prices", describe(change.draft().retail(), change.draft().wholesale()));
    return new MapSqlParameterSource()
        .addValue("actor", administratorId)
        .addValue(
            "action",
            change.stored().isPresent()
                ? "CATALOG_PRODUCT_IMPORTED_UPDATE"
                : "CATALOG_PRODUCT_IMPORTED_CREATE")
        .addValue("entity", change.id().toString())
        .addValue("before", before.map(json::writeValueAsString).orElse(null), Types.VARCHAR)
        .addValue("after", json.writeValueAsString(after))
        .addValue("now", now);
  }

  /** A reviewed row as it is stored. */
  private static Map<String, Object> describe(ImportRow row) {
    Map<String, Object> described = new LinkedHashMap<>();
    described.put("sku", row.sku());
    row.barcode().ifPresent(barcode -> described.put("barcode", barcode));
    described.put("categoryId", row.categoryId().toString());
    described.put("nameRu", row.names().ru());
    described.put("nameUz", row.names().uz());
    described.put("nameUzc", row.names().uzc());
    described.put("nameEn", row.names().en());
    row.allowedUnits()
        .ifPresent(
            units -> described.put("allowedUnits", units.stream().map(SaleUnit::name).toList()));
    described.put("packType", row.packaging().type().name());
    described.put("piecesPerBox", row.packaging().piecesPerBox());
    described.put("blocksPerBox", row.packaging().blocksPerBox());
    described.put("piecesPerBlock", row.packaging().piecesPerBlock());
    described.put("prices", describe(row.retail(), row.wholesale()));
    described.put("expectedVersion", row.expectedVersion().orElse(null));
    return described;
  }

  private static Map<String, Object> describe(PriceList retail, PriceList wholesale) {
    Map<String, Object> described = new LinkedHashMap<>();
    described.put("retail", describe(retail));
    described.put("wholesale", describe(wholesale));
    return described;
  }

  private static Map<String, String> describe(PriceList prices) {
    Map<String, String> described = new LinkedHashMap<>();
    for (SaleUnit unit : SaleUnit.values()) {
      prices.of(unit).ifPresent(price -> described.put(unit.name(), price.toDecimalString()));
    }
    return described;
  }

  /** A stored row; any way it is not one ends in an exception the caller turns into an answer. */
  private static ImportRow row(Map<?, ?> stored) {
    Map<?, ?> prices = (Map<?, ?>) stored.get("prices");
    List<?> units = (List<?>) stored.get("allowedUnits");
    Number version = (Number) stored.get("expectedVersion");
    return new ImportRow(
        (String) stored.get("sku"),
        Optional.ofNullable((String) stored.get("barcode")),
        StandardUuid.parse((String) stored.get("categoryId"))
            .orElseThrow(JdbcCatalogImports::unusable),
        new CatalogNames(
            (String) stored.get("nameRu"),
            (String) stored.get("nameUz"),
            (String) stored.get("nameUzc"),
            (String) stored.get("nameEn")),
        Optional.ofNullable(units)
            .map(names -> names.stream().map(name -> unit((String) name)).toList()),
        new Packaging(
            packType((String) stored.get("packType")),
            ((Number) stored.get("piecesPerBox")).intValue(),
            wholeNumber(stored.get("blocksPerBox")),
            wholeNumber(stored.get("piecesPerBlock"))),
        priceList((Map<?, ?>) prices.get("retail")),
        priceList((Map<?, ?>) prices.get("wholesale")),
        Optional.ofNullable(version).map(Number::intValue));
  }

  private static Integer wholeNumber(Object stored) {
    return stored == null ? null : ((Number) stored).intValue();
  }

  private static PriceList priceList(Map<?, ?> stored) {
    Map<SaleUnit, Uzs> prices = new EnumMap<>(SaleUnit.class);
    stored.forEach(
        (unit, amount) -> prices.put(unit((String) unit), Uzs.of(Long.parseLong((String) amount))));
    return new PriceList(prices);
  }

  private static SaleUnit unit(String name) {
    try {
      return SaleUnit.valueOf(name);
    } catch (IllegalArgumentException unknown) {
      throw unusable();
    }
  }

  private static PackType packType(String name) {
    try {
      return PackType.valueOf(name);
    } catch (IllegalArgumentException unknown) {
      throw unusable();
    }
  }

  private static ApplicationException unusable() {
    return new ApplicationException(ErrorCode.INVALID_IMPORT);
  }
}
