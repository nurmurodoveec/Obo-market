package uz.obo.platform.catalog;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Writes catalog rows for a test. Every product gets valid retail and wholesale prices unless the
 * test says otherwise; wholesale prices are recognisable (they end in 777) so a test can prove they
 * never reach a guest.
 */
final class CatalogFixture {

  private final JdbcClient jdbc;

  CatalogFixture(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  UUID category(String nameRu, int sortOrder) {
    return category(nameRu, nameRu, null, null, sortOrder, true);
  }

  UUID category(
      String nameRu, String nameUz, String nameUzc, String nameEn, int sortOrder, boolean active) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            INSERT INTO categories (id, name_ru, name_uz, name_uzc, name_en, sort_order, active)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """)
        .params(id, nameRu, nameUz, nameUzc, nameEn, sortOrder, active)
        .update();
    return id;
  }

  /** A type-A product: 12 blocks of 60 pieces, box 190 000, block 16 000. */
  ProductRow typeA(String sku, UUID categoryId) {
    ProductRow row = new ProductRow(sku, categoryId, "A", 720, 12, 60);
    row.retailBox = 190_000;
    row.retailSmall = 16_000L;
    return row;
  }

  /** A type-B product: 60 pieces in a box, box 16 000, no piece price of its own. */
  ProductRow typeB(String sku, UUID categoryId) {
    ProductRow row = new ProductRow(sku, categoryId, "B", 60, null, null);
    row.retailBox = 16_000;
    return row;
  }

  /** Makes the database run its deferred integrity checks now instead of at commit. */
  void verifyIntegrity() {
    jdbc.sql("SET CONSTRAINTS ALL IMMEDIATE").update();
    jdbc.sql("SET CONSTRAINTS ALL DEFERRED").update();
  }

  final class ProductRow {
    private final UUID id = UUID.randomUUID();
    private final String sku;
    private final UUID categoryId;
    private final String packType;
    private final int piecesPerBox;
    private final Integer blocksPerBox;
    private final Integer piecesPerBlock;
    private String nameRu;
    private String nameUz;
    private String nameUzc;
    private String nameEn;
    private String barcode;
    private String descriptionRu;
    private String descriptionUz;
    private String imageUrl;
    private String allowedUnits;
    private boolean active = true;
    private long retailBox;
    private Long retailSmall;

    private ProductRow(
        String sku,
        UUID categoryId,
        String packType,
        int piecesPerBox,
        Integer blocksPerBox,
        Integer piecesPerBlock) {
      this.sku = sku;
      this.categoryId = categoryId;
      this.packType = packType;
      this.piecesPerBox = piecesPerBox;
      this.blocksPerBox = blocksPerBox;
      this.piecesPerBlock = piecesPerBlock;
      this.nameRu = "Товар " + sku;
      this.nameUz = "Mahsulot " + sku;
    }

    ProductRow names(String nameRu, String nameUz) {
      this.nameRu = nameRu;
      this.nameUz = nameUz;
      return this;
    }

    ProductRow nameUzc(String nameUzc) {
      this.nameUzc = nameUzc;
      return this;
    }

    ProductRow nameEn(String nameEn) {
      this.nameEn = nameEn;
      return this;
    }

    ProductRow barcode(String barcode) {
      this.barcode = barcode;
      return this;
    }

    ProductRow descriptions(String descriptionRu, String descriptionUz) {
      this.descriptionRu = descriptionRu;
      this.descriptionUz = descriptionUz;
      return this;
    }

    ProductRow imageUrl(String imageUrl) {
      this.imageUrl = imageUrl;
      return this;
    }

    /** For example {@code "{BOX}"} or {@code "{PIECE,BOX}"}; not called means not restricted. */
    ProductRow allowedUnits(String postgresArray) {
      this.allowedUnits = postgresArray;
      return this;
    }

    ProductRow inactive() {
      this.active = false;
      return this;
    }

    /** The retail price of the smaller package: the block for type A, the piece for type B. */
    ProductRow retail(long box, Long blockOrPiece) {
      this.retailBox = box;
      this.retailSmall = blockOrPiece;
      return this;
    }

    UUID create() {
      jdbc.sql(
              """
              INSERT INTO products (id, sku, barcode, category_id, name_ru, name_uz, name_uzc,
                  name_en, description_ru, description_uz, pack_type, pieces_per_box,
                  blocks_per_box, pieces_per_block, image_url, allowed_units, active)
              VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS "PackType"), ?, ?, ?, ?,
                  CAST(? AS "SaleUnit"[]), ?)
              """)
          .params(
              id,
              sku,
              barcode,
              categoryId,
              nameRu,
              nameUz,
              nameUzc,
              nameEn,
              descriptionRu,
              descriptionUz,
              packType,
              piecesPerBox,
              blocksPerBox,
              piecesPerBlock,
              imageUrl,
              allowedUnits,
              active)
          .update();
      String smallUnit = packType.equals("A") ? "BLOCK" : "PIECE";
      price("RETAIL", "BOX", retailBox);
      price("WHOLESALE", "BOX", retailBox * 1000 + 777);
      if (retailSmall != null) {
        price("RETAIL", smallUnit, retailSmall);
        price("WHOLESALE", smallUnit, retailSmall * 1000 + 777);
      }
      return id;
    }

    private void price(String tier, String unit, long amount) {
      jdbc.sql(
              """
              INSERT INTO product_prices (product_id, pack_type, tier, unit, price_uzs)
              VALUES (?, CAST(? AS "PackType"), CAST(? AS "PriceTier"), CAST(? AS "SaleUnit"), ?)
              """)
          .params(id, packType, tier, unit, amount)
          .update();
    }
  }
}
