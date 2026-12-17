package uz.obo.platform.catalog.domain.importing;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import uz.obo.platform.catalog.domain.Packaging;
import uz.obo.platform.catalog.domain.PriceList;
import uz.obo.platform.catalog.domain.management.CatalogNames;
import uz.obo.platform.catalog.domain.management.ManagedProduct;
import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.PackType;
import uz.obo.platform.common.pack.SaleUnit;

/** Short ways to write import rows and stored products in tests. */
final class Imports {

  static final UUID SWEETS = UUID.fromString("3f0e8a52-5a4f-4d0c-9f43-0c1f6d2b7a11");
  static final UUID WAFERS = UUID.fromString("7a1c2d3e-4f50-4617-8899-aabbccddeeff");
  static final Packaging TYPE_A = new Packaging(PackType.A, 720, 12, 60);
  static final Packaging TYPE_B = new Packaging(PackType.B, 60, null, null);

  private Imports() {}

  static PriceList prices(long box) {
    return prices(Map.of(SaleUnit.BOX, box));
  }

  static PriceList prices(long box, SaleUnit smaller, long amount) {
    return prices(Map.of(SaleUnit.BOX, box, smaller, amount));
  }

  private static PriceList prices(Map<SaleUnit, Long> amounts) {
    Map<SaleUnit, Uzs> prices = new EnumMap<>(SaleUnit.class);
    amounts.forEach((unit, amount) -> prices.put(unit, Uzs.of(amount)));
    return new PriceList(prices);
  }

  /** A type-B row that says only what a row must say. */
  static ImportRow row(String sku) {
    return new ImportRow(
        sku,
        Optional.empty(),
        SWEETS,
        new CatalogNames("", "", null, null),
        Optional.empty(),
        TYPE_B,
        prices(16_000),
        prices(15_000),
        Optional.empty());
  }

  static ImportRow named(ImportRow row, String ru, String uz, String uzc, String en) {
    return new ImportRow(
        row.sku(),
        row.barcode(),
        row.categoryId(),
        new CatalogNames(ru, uz, uzc, en),
        row.allowedUnits(),
        row.packaging(),
        row.retail(),
        row.wholesale(),
        row.expectedVersion());
  }

  static ImportRow reviewedAt(ImportRow row, Integer version) {
    return new ImportRow(
        row.sku(),
        row.barcode(),
        row.categoryId(),
        row.names(),
        row.allowedUnits(),
        row.packaging(),
        row.retail(),
        row.wholesale(),
        Optional.ofNullable(version));
  }

  /**
   * A stored type-B product with every optional thing filled in, at version 7, archived: nothing
   * about it is what a new product would get.
   */
  static ManagedProduct stored(String sku) {
    return stored(
        sku,
        TYPE_B,
        List.of(SaleUnit.PIECE),
        prices(20_000, SaleUnit.PIECE, 400),
        prices(19_000, SaleUnit.PIECE, 380));
  }

  static ManagedProduct stored(
      String sku,
      Packaging packaging,
      List<SaleUnit> units,
      PriceList retail,
      PriceList wholesale) {
    return new ManagedProduct(
        UUID.nameUUIDFromBytes(sku.getBytes(java.nio.charset.StandardCharsets.UTF_8)),
        sku,
        "4780009998887",
        WAFERS,
        new CatalogNames("Вафли", "Vafli", "Вафли уз", "Wafers"),
        "Описание",
        "Tavsif",
        packaging.type(),
        packaging.piecesPerBox(),
        packaging.blocksPerBox(),
        packaging.piecesPerBlock(),
        "/api/media/0f0e0d0c-0b0a-4908-8706-050403020100.webp",
        false,
        7,
        Instant.parse("2026-01-02T03:04:05Z"),
        Instant.parse("2026-02-03T04:05:06Z"),
        units,
        retail,
        wholesale);
  }
}
