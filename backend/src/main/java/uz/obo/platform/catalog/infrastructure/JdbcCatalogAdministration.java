package uz.obo.platform.catalog.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;
import uz.obo.platform.catalog.domain.PriceList;
import uz.obo.platform.catalog.domain.management.CatalogAdministration;
import uz.obo.platform.catalog.domain.management.CatalogNames;
import uz.obo.platform.catalog.domain.management.CategoryDraft;
import uz.obo.platform.catalog.domain.management.ManagedCategory;
import uz.obo.platform.catalog.domain.management.ManagedProduct;
import uz.obo.platform.catalog.domain.management.ManagedProductFilter;
import uz.obo.platform.catalog.domain.management.ProductDraft;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.PackType;
import uz.obo.platform.common.pack.SaleUnit;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.page.PageResult;

/**
 * The catalog's tables as the administrator changes them, in plain SQL: every statement here is one
 * the system being replaced also runs, and reading it should not need knowledge of an ORM.
 */
@Repository
class JdbcCatalogAdministration implements CatalogAdministration {

  private static final int MAX_CATEGORIES = 2000;
  private static final Pattern LIKE_SPECIAL = Pattern.compile("[\\\\%_]");
  private static final DateTimeFormatter TIMESTAMP =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

  private static final String PRODUCTS =
      """
      SELECT id, sku, barcode, category_id, name_ru, name_uz, name_uzc, name_en, description_ru,
          description_uz, pack_type, pieces_per_box, blocks_per_box, pieces_per_block, image_url,
          active, version, created_at, updated_at,
          array_to_string(allowed_units, ',') AS allowed_units
      FROM products
      """;
  private static final String CATEGORIES =
      """
      SELECT c.id, c.name_ru, c.name_uz, c.name_uzc, c.name_en, c.sort_order, c.active, c.version,
          (SELECT count(*) FROM products p WHERE p.category_id = c.id) AS product_count
      FROM categories c
      """;

  private final JdbcClient jdbc;
  private final JsonMapper json;

  JdbcCatalogAdministration(JdbcClient jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  @Override
  public PageResult<ManagedProduct> products(ManagedProductFilter filter, PageQuery page) {
    StringBuilder where = new StringBuilder(" WHERE TRUE");
    Map<String, Object> params = new HashMap<>();
    filter
        .active()
        .ifPresent(active -> {
          where.append(" AND active = :active");
          params.put("active", active);
        });
    filter
        .categoryId()
        .ifPresent(category -> {
          where.append(" AND category_id = :category");
          params.put("category", category);
        });
    filter
        .search()
        .ifPresent(text -> {
          where.append(
              """
               AND (name_ru ILIKE :text OR name_uz ILIKE :text OR name_uzc ILIKE :text
                  OR name_en ILIKE :text OR sku ILIKE :text OR barcode ILIKE :text)
              """);
          params.put("text", "%" + LIKE_SPECIAL.matcher(text).replaceAll("\\\\$0") + "%");
        });
    List<Row> rows =
        jdbc.sql(PRODUCTS + where + " ORDER BY name_ru, id LIMIT :limit OFFSET :offset")
            .params(params)
            .param("limit", page.limit())
            .param("offset", page.offset())
            .query(JdbcCatalogAdministration::row)
            .list();
    long total =
        jdbc.sql("SELECT count(*) FROM products" + where).params(params).query(Long.class).single();
    return new PageResult<>(withPrices(rows), total);
  }

  @Override
  public Optional<ManagedProduct> product(UUID id) {
    List<Row> rows =
        jdbc.sql(PRODUCTS + " WHERE id = :id")
            .param("id", id)
            .query(JdbcCatalogAdministration::row)
            .list();
    return withPrices(rows).stream().findFirst();
  }

  @Override
  public ManagedProduct createProduct(ProductDraft draft, UUID administratorId, Instant now) {
    requireCategory(draft.categoryId());
    CatalogNames names = draft.namesOver(null);
    if (names.lacksRequiredUzbek(null)) {
      throw uzbekNameRequired("when creating or changing names");
    }
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            INSERT INTO products (id, sku, barcode, category_id, name_ru, name_uz, name_uzc,
                name_en, description_ru, description_uz, pack_type, pieces_per_box,
                blocks_per_box, pieces_per_block, active, allowed_units, created_at, updated_at)
            VALUES (:id, :sku, :barcode, :category, :nameRu, :nameUz, :nameUzc, :nameEn,
                :descriptionRu, :descriptionUz, CAST(:packType AS "PackType"), :piecesPerBox,
                :blocksPerBox, :piecesPerBlock, :active, CAST(:units AS "SaleUnit"[]), :now, :now)
            """)
        .param("id", id)
        .param("sku", draft.sku())
        .params(details(draft, names))
        .param("units", array(draft.allowedUnits().orElse(draft.packaging().saleUnits())))
        .param("now", Timestamp.from(now))
        .update();
    insertPrices(id, draft, now);
    ManagedProduct saved = product(id).orElseThrow();
    audit(administratorId, "CATALOG_PRODUCT_CREATED", id, null, describe(saved, true), now);
    return saved;
  }

  @Override
  public ManagedProduct updateProduct(
      UUID id, ProductDraft draft, int expectedVersion, UUID administratorId, Instant now) {
    requireCategory(draft.categoryId());
    ManagedProduct before = product(id).orElseThrow(JdbcCatalogAdministration::missing);
    // The SKU is how the shop and its documents know a product; a different one is another product.
    if (before.version() != expectedVersion || !before.sku().equals(draft.sku())) {
      throw changed();
    }
    CatalogNames names = draft.namesOver(before.names());
    if (names.lacksRequiredUzbek(before.names())) {
      throw uzbekNameRequired("when creating or changing names");
    }
    PackType packType = draft.packaging().type();
    requirePersonalPricesStillFit(id, before.packType(), draft);
    jdbc.sql("DELETE FROM product_prices WHERE product_id = :id").param("id", id).update();
    boolean newPackType = before.packType() != packType;
    if (newPackType) {
      // The stored choice of packages is checked against the pack type at once, so it has to
      // step aside before the type changes; the new choice is written with the type below.
      jdbc.sql("UPDATE products SET allowed_units = NULL WHERE id = :id").param("id", id).update();
    }
    int updated =
        jdbc.sql(
                """
                UPDATE products
                SET barcode = :barcode, category_id = :category, name_ru = :nameRu,
                    name_uz = :nameUz, name_uzc = :nameUzc, name_en = :nameEn,
                    description_ru = :descriptionRu, description_uz = :descriptionUz,
                    pack_type = CAST(:packType AS "PackType"), pieces_per_box = :piecesPerBox,
                    blocks_per_box = :blocksPerBox, pieces_per_block = :piecesPerBlock,
                    active = :active, version = version + 1, updated_at = :now
                WHERE id = :id AND version = :version
                """)
            .param("id", id)
            .param("version", expectedVersion)
            .params(details(draft, names))
            .param("now", Timestamp.from(now))
            .update();
    if (updated != 1) {
      throw changed();
    }
    if (draft.allowedUnits().isPresent() || newPackType) {
      jdbc.sql("UPDATE products SET allowed_units = CAST(:units AS \"SaleUnit\"[]) WHERE id = :id")
          .param("id", id)
          .param("units", array(draft.allowedUnits().orElse(draft.packaging().saleUnits())))
          .update();
    }
    insertPrices(id, draft, now);
    ManagedProduct saved = product(id).orElseThrow();
    audit(
        administratorId,
        "CATALOG_PRODUCT_UPDATED",
        id,
        describe(before, true),
        describe(saved, true),
        now);
    return saved;
  }

  @Override
  public ManagedProduct replaceImage(
      UUID id,
      int expectedVersion,
      String photoUrl,
      String mimeType,
      int sizeBytes,
      UUID administratorId,
      Instant now) {
    ManagedProduct before = product(id).orElseThrow(JdbcCatalogAdministration::missing);
    if (before.version() != expectedVersion) {
      throw changed();
    }
    int updated =
        jdbc.sql(
                """
                UPDATE products SET image_url = :url, version = version + 1, updated_at = :now
                WHERE id = :id AND version = :version
                """)
            .param("id", id)
            .param("version", expectedVersion)
            .param("url", photoUrl)
            .param("now", Timestamp.from(now))
            .update();
    if (updated != 1) {
      throw changed();
    }
    // A product has one picture, in the first place; the next upload takes that place over.
    jdbc.sql(
            """
            INSERT INTO product_images (product_id, url, mime_type, size_bytes, sort_order,
                created_at)
            VALUES (:id, :url, :mimeType, :sizeBytes, 0, :now)
            ON CONFLICT (product_id, sort_order)
            DO UPDATE SET url = EXCLUDED.url, mime_type = EXCLUDED.mime_type,
                size_bytes = EXCLUDED.size_bytes
            """)
        .param("id", id)
        .param("url", photoUrl)
        .param("mimeType", mimeType)
        .param("sizeBytes", sizeBytes)
        .param("now", Timestamp.from(now))
        .update();
    ManagedProduct saved = product(id).orElseThrow();
    audit(administratorId, "CATALOG_IMAGE_REPLACED", id, pictureOf(before), pictureOf(saved), now);
    return saved;
  }

  private static Map<String, Object> pictureOf(ManagedProduct product) {
    Map<String, Object> described = new LinkedHashMap<>();
    described.put("imageUrl", product.imageUrl());
    described.put("version", product.version());
    return described;
  }

  @Override
  public void deleteProduct(UUID id, int expectedVersion, UUID administratorId, Instant now) {
    // Holding the row keeps orders and personal prices from attaching to it while it is checked.
    jdbc.sql("SELECT id FROM products WHERE id = :id FOR UPDATE")
        .param("id", id)
        .query(UUID.class)
        .optional();
    ManagedProduct before = product(id).orElseThrow(JdbcCatalogAdministration::missing);
    if (before.version() != expectedVersion) {
      throw changed();
    }
    if (before.active()) {
      throw new ApplicationException(ErrorCode.PRODUCT_ARCHIVE_REQUIRED);
    }
    boolean inUse =
        jdbc.sql(
                """
                SELECT EXISTS (SELECT 1 FROM order_items WHERE product_id = :id)
                    OR EXISTS (SELECT 1 FROM customer_price_overrides WHERE product_id = :id)
                """)
            .param("id", id)
            .query(Boolean.class)
            .single();
    if (inUse) {
      throw new ApplicationException(ErrorCode.PRODUCT_IN_USE);
    }
    // The image files themselves stay in storage, for backups and for the history.
    jdbc.sql("DELETE FROM product_images WHERE product_id = :id").param("id", id).update();
    jdbc.sql("DELETE FROM product_prices WHERE product_id = :id").param("id", id).update();
    jdbc.sql("DELETE FROM products WHERE id = :id AND version = :version")
        .param("id", id)
        .param("version", expectedVersion)
        .update();
    Map<String, Object> after = new LinkedHashMap<>();
    after.put("deleted", true);
    after.put("sku", before.sku());
    after.put("mediaRetained", true);
    audit(administratorId, "CATALOG_PRODUCT_DELETED", id, describe(before, false), after, now);
  }

  @Override
  public List<ManagedCategory> categories() {
    return jdbc.sql(CATEGORIES + " ORDER BY c.sort_order, c.name_ru, c.id LIMIT :limit")
        .param("limit", MAX_CATEGORIES)
        .query(JdbcCatalogAdministration::category)
        .list();
  }

  @Override
  public ManagedCategory createCategory(CategoryDraft draft, UUID administratorId, Instant now) {
    UUID id = UUID.randomUUID();
    CatalogNames names = draft.namesOver(null);
    jdbc.sql(
            """
            INSERT INTO categories (id, name_ru, name_uz, name_uzc, name_en, sort_order, active,
                created_at, updated_at)
            VALUES (:id, :nameRu, :nameUz, :nameUzc, :nameEn, :sortOrder, :active, :now, :now)
            """)
        .param("id", id)
        .params(details(draft, names))
        .param("now", Timestamp.from(now))
        .update();
    ManagedCategory saved = category(id).orElseThrow();
    audit(administratorId, "CATALOG_CATEGORY_CREATED", id, null, describe(saved), now);
    return saved;
  }

  @Override
  public ManagedCategory updateCategory(
      UUID id, CategoryDraft draft, int expectedVersion, UUID administratorId, Instant now) {
    ManagedCategory before = category(id).orElseThrow(JdbcCatalogAdministration::missing);
    if (before.version() != expectedVersion) {
      throw changed();
    }
    CatalogNames names = draft.namesOver(before.names());
    if (names.lacksRequiredUzbek(before.names())) {
      throw uzbekNameRequired("when changing names");
    }
    int updated =
        jdbc.sql(
                """
                UPDATE categories
                SET name_ru = :nameRu, name_uz = :nameUz, name_uzc = :nameUzc, name_en = :nameEn,
                    sort_order = :sortOrder, active = :active, version = version + 1,
                    updated_at = :now
                WHERE id = :id AND version = :version
                """)
            .param("id", id)
            .param("version", expectedVersion)
            .params(details(draft, names))
            .param("now", Timestamp.from(now))
            .update();
    if (updated != 1) {
      throw changed();
    }
    ManagedCategory saved = category(id).orElseThrow();
    audit(administratorId, "CATALOG_CATEGORY_UPDATED", id, describe(before), describe(saved), now);
    return saved;
  }

  @Override
  public void deleteCategory(UUID id, int expectedVersion, UUID administratorId, Instant now) {
    // Holding the row keeps a product from moving into the category while it is checked.
    jdbc.sql("SELECT id FROM categories WHERE id = :id FOR UPDATE")
        .param("id", id)
        .query(UUID.class)
        .optional();
    ManagedCategory before = category(id).orElseThrow(JdbcCatalogAdministration::missing);
    if (before.version() != expectedVersion) {
      throw changed();
    }
    if (before.productCount() > 0) {
      throw new ApplicationException(ErrorCode.CATEGORY_IN_USE);
    }
    jdbc.sql("DELETE FROM categories WHERE id = :id AND version = :version")
        .param("id", id)
        .param("version", expectedVersion)
        .update();
    audit(
        administratorId,
        "CATALOG_CATEGORY_DELETED",
        id,
        describe(before),
        Map.of("deleted", true),
        now);
  }

  private Optional<ManagedCategory> category(UUID id) {
    return jdbc.sql(CATEGORIES + " WHERE c.id = :id")
        .param("id", id)
        .query(JdbcCatalogAdministration::category)
        .optional();
  }

  private void requireCategory(UUID categoryId) {
    boolean exists =
        jdbc.sql("SELECT EXISTS (SELECT 1 FROM categories WHERE id = :id)")
            .param("id", categoryId)
            .query(Boolean.class)
            .single();
    if (!exists) {
      throw new ApplicationException(ErrorCode.CATEGORY_NOT_FOUND);
    }
  }

  /**
   * Customers' personal prices belong to a pack type and must still leave a piece worth at least
   * one so'm in the new package size. They are the customers' agreements: the administrator removes
   * or changes them knowingly, a product edit never does it on the side.
   */
  private void requirePersonalPricesStillFit(UUID id, PackType storedType, ProductDraft draft) {
    record Personal(SaleUnit unit, long price) {}
    List<Personal> personal =
        jdbc.sql(
                "SELECT unit, special_price_uzs FROM customer_price_overrides"
                    + " WHERE product_id = :id")
            .param("id", id)
            .query((row, index) ->
                new Personal(
                    SaleUnit.valueOf(row.getString("unit")), row.getLong("special_price_uzs")))
            .list();
    PackType type = draft.packaging().type();
    if (storedType != type && !personal.isEmpty()) {
      throw new ApplicationException(ErrorCode.OVERRIDE_INCOMPATIBLE);
    }
    SaleUnit holdsThePieces = type == PackType.A ? SaleUnit.BLOCK : SaleUnit.BOX;
    int pieces =
        type == PackType.A ? draft.packaging().piecesPerBlock() : draft.packaging().piecesPerBox();
    boolean tooCheap =
        personal.stream()
            .anyMatch(price -> price.unit() == holdsThePieces && price.price() < (pieces + 1L) / 2);
    if (tooCheap) {
      throw new ApplicationException(
          ErrorCode.OVERRIDE_INCOMPATIBLE,
          "Existing customer prices are incompatible with this package size");
    }
  }

  private void insertPrices(UUID productId, ProductDraft draft, Instant now) {
    for (PriceTier tier : PriceTier.values()) {
      PriceList prices = tier == PriceTier.RETAIL ? draft.retail() : draft.wholesale();
      for (SaleUnit unit : SaleUnit.values()) {
        Optional<Uzs> price = prices.of(unit);
        if (price.isEmpty()) {
          continue;
        }
        jdbc.sql(
                """
                INSERT INTO product_prices (product_id, pack_type, tier, unit, price_uzs,
                    updated_at)
                VALUES (:product, CAST(:packType AS "PackType"), CAST(:tier AS "PriceTier"),
                    CAST(:unit AS "SaleUnit"), :price, :now)
                """)
            .param("product", productId)
            .param("packType", draft.packaging().type().name())
            .param("tier", tier.name())
            .param("unit", unit.name())
            .param("price", price.get().amount())
            .param("now", Timestamp.from(now))
            .update();
      }
    }
  }

  private List<ManagedProduct> withPrices(List<Row> rows) {
    if (rows.isEmpty()) {
      return List.of();
    }
    record Price(UUID productId, PriceTier tier, SaleUnit unit, Uzs price) {}
    List<Price> prices =
        jdbc.sql(
                "SELECT product_id, tier, unit, price_uzs FROM product_prices"
                    + " WHERE product_id IN (:ids)")
            .param("ids", rows.stream().map(Row::id).toList())
            .query((row, index) ->
                new Price(
                    row.getObject("product_id", UUID.class),
                    PriceTier.valueOf(row.getString("tier")),
                    SaleUnit.valueOf(row.getString("unit")),
                    Uzs.of(row.getLong("price_uzs"))))
            .list();
    return rows.stream()
        .map(row -> {
          Map<PriceTier, Map<SaleUnit, Uzs>> byTier = new EnumMap<>(PriceTier.class);
          for (PriceTier tier : PriceTier.values()) {
            byTier.put(tier, new EnumMap<>(SaleUnit.class));
          }
          prices.stream()
              .filter(price -> price.productId().equals(row.id()))
              .forEach(price -> byTier.get(price.tier()).put(price.unit(), price.price()));
          return row.with(
              new PriceList(byTier.get(PriceTier.RETAIL)),
              new PriceList(byTier.get(PriceTier.WHOLESALE)));
        })
        .toList();
  }

  /** A product row before its prices are attached. */
  private record Row(UUID id, ManagedProduct withoutPrices) {
    ManagedProduct with(PriceList retail, PriceList wholesale) {
      ManagedProduct p = withoutPrices;
      return new ManagedProduct(
          p.id(),
          p.sku(),
          p.barcode(),
          p.categoryId(),
          p.names(),
          p.descriptionRu(),
          p.descriptionUz(),
          p.packType(),
          p.piecesPerBox(),
          p.blocksPerBox(),
          p.piecesPerBlock(),
          p.imageUrl(),
          p.active(),
          p.version(),
          p.createdAt(),
          p.updatedAt(),
          p.allowedUnits(),
          retail,
          wholesale);
    }
  }

  private static Row row(ResultSet row, int index) throws SQLException {
    PackType packType = PackType.valueOf(row.getString("pack_type"));
    String units = row.getString("allowed_units");
    UUID id = row.getObject("id", UUID.class);
    return new Row(
        id,
        new ManagedProduct(
            id,
            row.getString("sku"),
            row.getString("barcode"),
            row.getObject("category_id", UUID.class),
            new CatalogNames(
                row.getString("name_ru"),
                row.getString("name_uz"),
                row.getString("name_uzc"),
                row.getString("name_en")),
            row.getString("description_ru"),
            row.getString("description_uz"),
            packType,
            row.getInt("pieces_per_box"),
            row.getObject("blocks_per_box", Integer.class),
            row.getObject("pieces_per_block", Integer.class),
            row.getString("image_url"),
            row.getBoolean("active"),
            row.getInt("version"),
            row.getTimestamp("created_at").toInstant(),
            row.getTimestamp("updated_at").toInstant(),
            // Products older than the choice of packages are sold in every package of their type.
            units == null
                ? (packType == PackType.A
                    ? List.of(SaleUnit.BOX, SaleUnit.BLOCK)
                    : List.of(SaleUnit.BOX, SaleUnit.PIECE))
                : Arrays.stream(units.split(",")).map(SaleUnit::valueOf).toList(),
            new PriceList(Map.of()),
            new PriceList(Map.of())));
  }

  private static ManagedCategory category(ResultSet row, int index) throws SQLException {
    return new ManagedCategory(
        row.getObject("id", UUID.class),
        new CatalogNames(
            row.getString("name_ru"),
            row.getString("name_uz"),
            row.getString("name_uzc"),
            row.getString("name_en")),
        row.getInt("sort_order"),
        row.getBoolean("active"),
        row.getInt("version"),
        row.getLong("product_count"));
  }

  private static Map<String, Object> details(ProductDraft draft, CatalogNames names) {
    Map<String, Object> details = new HashMap<>();
    details.put("barcode", draft.barcode());
    details.put("category", draft.categoryId());
    details.put("nameRu", names.ru());
    details.put("nameUz", names.uz());
    details.put("nameUzc", names.uzc());
    details.put("nameEn", names.en());
    details.put("descriptionRu", draft.descriptionRu());
    details.put("descriptionUz", draft.descriptionUz());
    details.put("packType", draft.packaging().type().name());
    details.put("piecesPerBox", draft.packaging().piecesPerBox());
    details.put("blocksPerBox", draft.packaging().blocksPerBox());
    details.put("piecesPerBlock", draft.packaging().piecesPerBlock());
    details.put("active", draft.active());
    return details;
  }

  private static Map<String, Object> details(CategoryDraft draft, CatalogNames names) {
    Map<String, Object> details = new HashMap<>();
    details.put("nameRu", names.ru());
    details.put("nameUz", names.uz());
    details.put("nameUzc", names.uzc());
    details.put("nameEn", names.en());
    details.put("sortOrder", draft.sortOrder());
    details.put("active", draft.active());
    return details;
  }

  private static String array(List<SaleUnit> units) {
    return units.stream().map(SaleUnit::name).collect(Collectors.joining(",", "{", "}"));
  }

  private void audit(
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

  /** A product in the audit log, in the shape the system being replaced writes. */
  private static Map<String, Object> describe(ManagedProduct product, boolean withAllowedUnits) {
    Map<String, Object> described = new LinkedHashMap<>();
    described.put("id", product.id().toString());
    described.put("sku", product.sku());
    described.put("barcode", product.barcode());
    described.put("categoryId", product.categoryId().toString());
    described.put("nameRu", product.names().ru());
    described.put("nameUz", product.names().uz());
    described.put("nameUzc", product.names().uzc());
    described.put("nameEn", product.names().en());
    described.put("descriptionRu", product.descriptionRu());
    described.put("descriptionUz", product.descriptionUz());
    described.put("packType", product.packType().name());
    described.put("piecesPerBox", product.piecesPerBox());
    described.put("blocksPerBox", product.blocksPerBox());
    described.put("piecesPerBlock", product.piecesPerBlock());
    described.put("imageUrl", product.imageUrl());
    described.put("active", product.active());
    described.put("version", product.version());
    described.put("createdAt", TIMESTAMP.format(product.createdAt()));
    described.put("updatedAt", TIMESTAMP.format(product.updatedAt()));
    if (withAllowedUnits) {
      described.put("allowedUnits", product.allowedUnits().stream().map(SaleUnit::name).toList());
    }
    Map<String, Object> prices = new LinkedHashMap<>();
    prices.put("retail", describe(product.retail()));
    prices.put("wholesale", describe(product.wholesale()));
    described.put("prices", prices);
    return described;
  }

  private static Map<String, String> describe(PriceList prices) {
    Map<String, String> described = new LinkedHashMap<>();
    for (SaleUnit unit : SaleUnit.values()) {
      prices.of(unit).ifPresent(price -> described.put(unit.name(), price.toDecimalString()));
    }
    return described;
  }

  private static Map<String, Object> describe(ManagedCategory category) {
    Map<String, Object> described = new LinkedHashMap<>();
    described.put("id", category.id().toString());
    described.put("nameRu", category.names().ru());
    described.put("nameUz", category.names().uz());
    described.put("nameUzc", category.names().uzc());
    described.put("nameEn", category.names().en());
    described.put("sortOrder", category.sortOrder());
    described.put("active", category.active());
    described.put("version", category.version());
    return described;
  }

  private static ApplicationException uzbekNameRequired(String when) {
    return new ApplicationException(
        ErrorCode.UZ_NAME_REQUIRED, "An Uzbek Latin name is required " + when);
  }

  private static ApplicationException changed() {
    return new ApplicationException(ErrorCode.VERSION_CONFLICT);
  }

  private static ApplicationException missing() {
    return new ApplicationException(ErrorCode.NOT_FOUND, "The catalog record was not found");
  }
}
