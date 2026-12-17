package uz.obo.platform.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.ApiResults.assertError;
import static uz.obo.platform.testing.ApiResults.body;
import static uz.obo.platform.testing.Failures.assertFailsWith;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import uz.obo.platform.catalog.application.CatalogImportService;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.security.Tokens;
import uz.obo.platform.identity.application.AuthService;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.testing.CatalogFixture;
import uz.obo.platform.testing.IdentityFixture;
import uz.obo.platform.testing.MovableClock;
import uz.obo.platform.testing.Workbooks;

/** Importing products from a file: template, review and apply, end to end against PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@Import(MovableClock.Configuration.class)
class CatalogImportApiIT {

  private static final String ORIGIN = "https://shop.test";
  private static final String SESSION_COOKIE = "__Host-obo_session";
  private static final String OTHER_TOKEN = "t".repeat(43);
  private static final String INVALID = "The request is invalid";
  private static final String IMPORT = "/api/admin/products/import";
  private static final String COLUMNS =
      "sku,name_uz,name_ru,name_uzc,name_en,category_id,pack_type,pieces_per_box,blocks_per_box,"
          + "pieces_per_block,retail_box_price_uzs,retail_block_price_uzs,"
          + "wholesale_box_price_uzs,wholesale_block_price_uzs,barcode";
  private static final String PHOTO = "/api/media/0f0e0d0c-0b0a-4908-8706-050403020100.webp";
  private static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired MockMvcTester mvc;
  @Autowired JdbcClient jdbc;
  @Autowired EntityManager entityManager;
  @Autowired MovableClock clock;
  @Autowired CatalogImportService imports;
  @Autowired AuthService auth;

  IdentityFixture identity;
  CatalogFixture catalog;
  UUID admin;
  UUID sweets;
  UUID wafersCategory;

  /** A type-B product with everything a product can have, archived, at version 4. */
  UUID wafers;

  @BeforeEach
  void anAdministratorAndACatalog() {
    clock.reset();
    identity = new IdentityFixture(jdbc, entityManager);
    catalog = new CatalogFixture(jdbc);
    admin = identity.admin("owner");
    identity.liveSession(admin);
    sweets = catalog.category("Сладости", 10);
    wafersCategory = catalog.category("Вафли", 20);
    wafers =
        catalog
            .typeB("WF-001", wafersCategory)
            .names("Вафли", "Vafli")
            .nameUzc("Вафли уз")
            .nameEn("Wafers")
            .barcode("4780009998887")
            .descriptions("Описание", "Tavsif")
            .imageUrl(PHOTO)
            .allowedUnits("{PIECE}")
            .inactive()
            .retail(16_000, 300L)
            .wholesale(15_000, 280L)
            .create();
    // A version that is not where every product starts, so a test cannot pass by luck.
    jdbc.sql("UPDATE products SET version = 4 WHERE id = ?").param(wafers).update();
  }

  /** A new type-A product and a change to the stored wafers. */
  private String twoProducts() {
    return csv(
        "CH-002,Shokolad yangi,Шоколад новый,,,%s,A,720,12,60,190000,16000,180000,15000,478000111"
            .formatted(sweets),
        "WF-001,,,,,%s,B,48,,,17000,,16500,,".formatted(sweets));
  }

  @Nested
  class TheTemplate {

    @Test
    void isACsvFileOfTheColumnNamesToDownload() {
      MvcTestResult result = get(IMPORT + "/template", IdentityFixture.SESSION_TOKEN);

      assertThat(result)
          .hasStatusOk()
          .hasHeader("Content-Type", "text/csv;charset=UTF-8")
          .hasHeader("Content-Disposition", "attachment; filename=\"obo-products-template.csv\"")
          .hasHeader("Cache-Control", "no-store")
          .hasHeader("X-Content-Type-Options", "nosniff");
      byte[] file = result.getResponse().getContentAsByteArray();
      // the mark that makes a spreadsheet program read it as UTF-8, then one line
      assertThat(Arrays.copyOf(file, 3)).containsExactly(0xEF, 0xBB, 0xBF);
      assertThat(new String(file, 3, file.length - 3, StandardCharsets.UTF_8))
          .isEqualTo(COLUMNS + "\r\n");
    }

    @Test
    void filledInAndUploadedItIsAccepted() {
      byte[] template =
          get(IMPORT + "/template", IdentityFixture.SESSION_TOKEN)
              .getResponse()
              .getContentAsByteArray();
      String filled =
          new String(template, StandardCharsets.UTF_8)
              + "CH-002,Shokolad,,,,%s,B,60,,,16000,,15000,,\r\n".formatted(sweets);

      MvcTestResult result = preview("template.csv", filled.getBytes(StandardCharsets.UTF_8));

      assertThat(result).hasStatusOk();
      assertThat(result).bodyJson().extractingPath("$.summary.created").isEqualTo(1);
    }

    @Test
    void isTheAdministratorsAndTakesNoParameters() {
      assertThat(mvc.get().uri(IMPORT + "/template")).hasStatus(401);
      UUID employee = identity.employee("dilnoza.kassa", "Dilnoza");
      identity.session(employee, OTHER_TOKEN, Duration.ofMinutes(1), Duration.ZERO);
      assertThat(get(IMPORT + "/template", OTHER_TOKEN)).hasStatus(403);
      assertError(
          get(IMPORT + "/template?format=xlsx", IdentityFixture.SESSION_TOKEN),
          400,
          "INVALID_REQUEST",
          INVALID);
    }
  }

  @Nested
  class Reviewing {

    @Test
    void answersWhatApplyingTheFileWouldCreateAndChange() {
      Instant before = clock.instant();

      MvcTestResult result =
          preview("Mahsulotlar.csv", twoProducts().getBytes(StandardCharsets.UTF_8));

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      Map<String, Object> answer = JsonPath.read(body(result), "$");
      assertThat(answer).containsOnlyKeys("previewToken", "expiresAt", "summary", "rows");
      String token = (String) answer.get("previewToken");
      assertThat(token).matches("[A-Za-z0-9_-]{43}");
      String expiresAt = (String) answer.get("expiresAt");
      assertThat(expiresAt).matches("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d\\.\\d{3}Z");
      assertThat(Instant.parse(expiresAt))
          .isBetween(
              before.plus(Duration.ofMinutes(15)).truncatedTo(ChronoUnit.MILLIS),
              clock.instant().plus(Duration.ofMinutes(15)));
      assertThat(answer.get("summary"))
          .isEqualTo(json("{\"total\":2,\"created\":1,\"updated\":1,\"errors\":0}"));
      assertThat(answer.get("rows"))
          .isEqualTo(
              json(
                  """
                  [{"row":2,"sku":"CH-002","action":"CREATE","errors":[],"product":{
                      "sku":"CH-002","barcode":"478000111","categoryId":"%s",
                      "nameRu":"Шоколад новый","nameUz":"Shokolad yangi","nameUzc":null,
                      "nameEn":null,"packType":"A","piecesPerBox":720,"blocksPerBox":12,
                      "piecesPerBlock":60,
                      "prices":{"retail":{"BOX":"190000","BLOCK":"16000"},
                          "wholesale":{"BOX":"180000","BLOCK":"15000"}},
                      "expectedVersion":null}},
                   {"row":3,"sku":"WF-001","action":"UPDATE","errors":[],"product":{
                      "sku":"WF-001","categoryId":"%s",
                      "nameRu":"Вафли","nameUz":"Vafli","nameUzc":"Вафли уз","nameEn":"Wafers",
                      "packType":"B","piecesPerBox":48,"blocksPerBox":null,"piecesPerBlock":null,
                      "prices":{"retail":{"BOX":"17000"},"wholesale":{"BOX":"16500"}},
                      "expectedVersion":4}}]
                  """
                      .formatted(sweets, sweets)));
      // the keys a row leaves for the stored product to decide are not there at all
      Map<String, Object> change = JsonPath.read(body(result), "$.rows[1].product");
      assertThat(change).doesNotContainKeys("barcode", "allowedUnits").containsKey("nameUzc");
    }

    @Test
    void savesNothingButTheReviewItself() {
      byte[] file = twoProducts().getBytes(StandardCharsets.UTF_8);

      MvcTestResult result = preview("products.csv", file);

      String token = JsonPath.read(body(result), "$.previewToken");
      String expiresAt = JsonPath.read(body(result), "$.expiresAt");
      Map<String, Object> stored =
          jdbc.sql(
                  """
                  SELECT token_hash, actor_user_id, credential_version, source_hash,
                      CAST(rows_json AS text) AS rows, created_at, expires_at, applied_at,
                      result_json
                  FROM catalog_import_previews
                  """)
              .query()
              .singleRow();
      assertThat(stored.get("token_hash")).isEqualTo(Tokens.sha256(token));
      assertThat(stored.get("actor_user_id")).isEqualTo(admin);
      assertThat(stored.get("credential_version")).isEqualTo(1);
      assertThat(stored.get("source_hash")).isEqualTo(sha256(file));
      assertThat(((Timestamp) stored.get("expires_at")).toInstant())
          .isEqualTo(Instant.parse(expiresAt))
          .isEqualTo(
              ((Timestamp) stored.get("created_at")).toInstant().plus(Duration.ofMinutes(15)));
      assertThat(stored.get("applied_at")).isNull();
      assertThat(stored.get("result_json")).isNull();
      // the rows are kept exactly as they were answered
      assertThat(json((String) stored.get("rows")))
          .isEqualTo(JsonPath.<List<Object>>read(body(result), "$.rows[*].product"));

      assertThat(jdbc.sql("SELECT count(*) FROM products").query(Long.class).single()).isEqualTo(1);
      assertThat(productLine(wafers)).isEqualTo("Вафли|Vafli|" + wafersCategory + "|60|4|false");
      assertThat(jdbc.sql("SELECT count(*) FROM audit_log").query(Long.class).single()).isZero();
    }

    @Test
    void answersAndKeepsThePackagesARowChoosesInItsOrder() {
      String file =
          "sku,category_id,pack_type,pieces_per_box,retail_box_price_uzs,wholesale_box_price_uzs,"
              + "allowed_units\n"
              + "WF-001,%s,B,60,16000,15000,PIECE|BOX\n".formatted(sweets);

      MvcTestResult result = preview("products.csv", file.getBytes(StandardCharsets.UTF_8));

      assertThat(JsonPath.<List<String>>read(body(result), "$.rows[0].product.allowedUnits"))
          .containsExactly("PIECE", "BOX");
      String stored =
          jdbc.sql("SELECT CAST(rows_json AS text) FROM catalog_import_previews")
              .query(String.class)
              .single();
      assertThat(JsonPath.<List<String>>read(stored, "$[0].allowedUnits"))
          .containsExactly("PIECE", "BOX");
      assertThat(json(stored))
          .isEqualTo(JsonPath.<List<Object>>read(body(result), "$.rows[*].product"));
    }

    @Test
    void answersTheVeryTimeItStoresToTheMillisecond() {
      // a moment the database would round up to the next millisecond
      Instant second = Instant.now().truncatedTo(ChronoUnit.SECONDS);
      clock.holdAt(second.plusNanos(123_789_000));

      MvcTestResult result =
          preview("products.csv", twoProducts().getBytes(StandardCharsets.UTF_8));

      assertThat(result).hasStatusOk();
      assertThat(Instant.parse(JsonPath.<String>read(body(result), "$.expiresAt")))
          .isEqualTo(second.plusMillis(123).plus(Duration.ofMinutes(15)));
      Map<String, Object> stored =
          jdbc.sql("SELECT created_at, expires_at FROM catalog_import_previews")
              .query()
              .singleRow();
      assertThat(((Timestamp) stored.get("created_at")).toInstant())
          .isEqualTo(second.plusMillis(123));
      assertThat(((Timestamp) stored.get("expires_at")).toInstant())
          .isEqualTo(second.plusMillis(123).plus(Duration.ofMinutes(15)));
    }

    @Test
    void readsAWorkbookTheSameWayAsTheSameRowsInCsv() {
      List<List<Object>> rows = new ArrayList<>();
      rows.add(new ArrayList<>(List.of(COLUMNS.split(","))));
      rows.add(
          Arrays.asList(
              "CH-002",
              "Shokolad yangi",
              "Шоколад новый",
              null,
              null,
              sweets.toString(),
              "A",
              720,
              12,
              60,
              190_000,
              16_000,
              180_000,
              15_000,
              478_000_111));
      rows.add(
          Arrays.asList(
              "WF-001",
              null,
              null,
              null,
              null,
              sweets.toString(),
              "B",
              48,
              null,
              null,
              17_000,
              null,
              16_500));

      MvcTestResult workbook = preview("Mahsulotlar.XLSX", Workbooks.xlsx(rows));
      MvcTestResult text = preview("products.Csv", twoProducts().getBytes(StandardCharsets.UTF_8));

      assertThat(workbook).hasStatusOk();
      assertThat(JsonPath.<Object>read(body(workbook), "$.rows"))
          .isEqualTo(JsonPath.<Object>read(body(text), "$.rows"));
      assertThat(JsonPath.<Object>read(body(workbook), "$.summary"))
          .isEqualTo(JsonPath.<Object>read(body(text), "$.summary"));
      // each review has its own token
      assertThat(JsonPath.<String>read(body(workbook), "$.previewToken"))
          .isNotEqualTo(JsonPath.<String>read(body(text), "$.previewToken"));
      assertThat(
              jdbc.sql("SELECT count(*) FROM catalog_import_previews").query(Long.class).single())
          .isEqualTo(2);
    }

    @Test
    void saysWhatIsWrongWithEachRowAndThenOffersNothingToApply() {
      String file =
          csv(
              "CH-002,Shokolad,,,,%s,A,720,12,60,190000,16000,180000,15000,".formatted(sweets),
              ",Nomsiz,,,,%s,B,sixty,,,0,,15000,,".formatted(sweets),
              "",
              "CH-003,,Без узбекского,,,%s,B,60,,,16000,,15000,,".formatted(sweets),
              "CH-004,Shokolad,,,,%s,B,60,,,16000,,15000,,".formatted(UUID.randomUUID()),
              "CH-002,Takror,,,,%s,B,60,,,16000,,15000,,".formatted(sweets),
              "WF-001,,=Вафли,,,%s,B,60,,,16000,,15000,,".formatted(sweets));

      MvcTestResult result = preview("products.csv", file.getBytes(StandardCharsets.UTF_8));

      assertThat(result).hasStatusOk();
      Map<String, Object> answer = JsonPath.read(body(result), "$");
      assertThat(answer).containsEntry("previewToken", null).containsEntry("expiresAt", null);
      assertThat(answer.get("summary"))
          .isEqualTo(json("{\"total\":6,\"created\":1,\"updated\":0,\"errors\":5}"));
      assertThat(JsonPath.<List<Object>>read(body(result), "$.rows[*].row"))
          .containsExactly(2, 3, 5, 6, 7, 8);
      assertThat(JsonPath.<List<Object>>read(body(result), "$.rows[*].action"))
          .containsExactly("CREATE", "ERROR", "ERROR", "ERROR", "ERROR", "ERROR");
      assertThat(JsonPath.<Object>read(body(result), "$.rows[1]"))
          .isEqualTo(
              json(
                  """
                  {"row":3,"sku":"","action":"ERROR","errors":[
                    {"field":"sku","code":"INVALID_VALUE","message":"The field value is invalid"},
                    {"field":"piecesPerBox","code":"PACKAGING",
                     "message":"The package quantities are invalid"},
                    {"field":"prices.retail.BOX","code":"INVALID_VALUE",
                     "message":"The field value is invalid"}]}
                  """));
      assertThat(JsonPath.<Object>read(body(result), "$.rows[2].errors"))
          .isEqualTo(
              json(
                  """
                  [{"field":"nameUz","code":"UZ_NAME_REQUIRED",
                    "message":"An Uzbek Latin name is required for a new product or a name change"}]
                  """));
      assertThat(JsonPath.<Object>read(body(result), "$.rows[3].errors"))
          .isEqualTo(
              json(
                  """
                  [{"field":"categoryId","code":"CATEGORY_NOT_FOUND",
                    "message":"The category does not exist"}]
                  """));
      assertThat(JsonPath.<Object>read(body(result), "$.rows[4].errors"))
          .isEqualTo(
              json(
                  """
                  [{"field":"sku","code":"DUPLICATE_SKU",
                    "message":"The SKU is repeated in this file"}]
                  """));
      assertThat(JsonPath.<Object>read(body(result), "$.rows[5].errors"))
          .isEqualTo(
              json(
                  """
                  [{"field":"nameRu","code":"FORMULA",
                    "message":"Formula-like values are not accepted"}]
                  """));
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.rows[5]"))
          .doesNotContainKey("product");
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.rows[0]"))
          .containsKey("product");
      assertThat(
              jdbc.sql("SELECT count(*) FROM catalog_import_previews").query(Long.class).single())
          .isZero();
    }

    @Test
    void refusesAFileItCannotImportAsAWhole() {
      Map<String, String> refusals =
          Map.ofEntries(
              Map.entry("products.txt", "Only CSV and XLSX imports are supported"),
              Map.entry("products.xls", "Only CSV and XLSX imports are supported"),
              Map.entry("products.csv.exe", "Only CSV and XLSX imports are supported"),
              Map.entry("products", "Only CSV and XLSX imports are supported"));
      refusals.forEach((name, why) ->
          assertError(
              preview(name, twoProducts().getBytes(StandardCharsets.UTF_8)),
              400,
              "INVALID_IMPORT_FILE",
              why));
      assertFileRefused("a.csv", "sku,name\n\"WF", "CSV structure is invalid");
      assertError(
          preview("a.csv", twoProducts().getBytes(Charset.forName("windows-1251"))),
          400,
          "INVALID_IMPORT_FILE",
          "CSV must use UTF-8 encoding");
      assertFileRefused("a.csv", COLUMNS + "\r\n", "Import requires 1 to 2000 product rows");
      assertFileRefused("a.csv", "\uFEFF\r\n,,\r\n", "Import requires 1 to 2000 product rows");
      assertFileRefused(
          "a.csv",
          COLUMNS + "\n" + "x,,,,,,,,,,,,,,\n".repeat(2001),
          "Import requires 1 to 2000 product rows");
      assertFileRefused(
          "a.csv",
          twoProducts().replace("sku,", "article,"),
          "Import headers do not match the template");
      assertFileRefused(
          "a.xlsx", twoProducts(), "The spreadsheet archive is unsupported or unsafe");
      assertError(
          preview(
              "a.xlsx",
              Workbooks.zip(
                  Workbooks.partsOf(
                      Workbooks.sheet("<row r=\"1\"><c r=\"A1\"><f>1+1</f><v>2</v></c></row>"),
                      null))),
          400,
          "INVALID_IMPORT_FILE",
          "Spreadsheet cells must contain text or whole numbers, without formulas");
      assertThat(
              jdbc.sql("SELECT count(*) FROM catalog_import_previews").query(Long.class).single())
          .isZero();
    }

    @Test
    void refusesAnUploadThatIsNotAFile() {
      assertError(
          send(IMPORT + "/preview", "{\"filename\":\"a.csv\",\"contentBase64\":\"AQI\"}"),
          400,
          "INVALID_UPLOAD",
          "The upload is invalid");
      assertError(
          send(IMPORT + "/preview", "{\"filename\":\"../a.csv\",\"contentBase64\":\"AQID\"}"),
          400,
          "INVALID_UPLOAD",
          "The upload is invalid");
    }

    @Test
    void refusesABodyThatIsNotExactlyAnUpload() {
      String content = base64(twoProducts().getBytes(StandardCharsets.UTF_8));
      List<String> broken =
          List.of(
              "{}",
              "{\"filename\":\"a.csv\"}",
              "{\"contentBase64\":\"%s\"}".formatted(content),
              "{\"filename\":\"a.csv\",\"contentBase64\":\"%s\",\"version\":1}".formatted(content),
              "{\"filename\":\"\",\"contentBase64\":\"%s\"}".formatted(content),
              "{\"filename\":\"%s\",\"contentBase64\":\"%s\"}"
                  .formatted("x".repeat(157) + ".csv", content),
              "{\"filename\":7,\"contentBase64\":\"%s\"}".formatted(content),
              "{\"filename\":\"a.csv\",\"contentBase64\":\"\"}",
              "{\"filename\":\"a.csv\",\"contentBase64\":null}",
              "[]");
      for (String body : broken) {
        assertError(send(IMPORT + "/preview", body), 400, "INVALID_REQUEST", INVALID);
      }
      assertError(
          send(
              IMPORT + "/preview?dryRun=1",
              "{\"filename\":\"a.csv\",\"contentBase64\":\"%s\"}".formatted(content)),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertThat(
              send(
                  IMPORT + "/preview",
                  "{\"filename\":\"%s\",\"contentBase64\":\"%s\"}"
                      .formatted("x".repeat(156) + ".csv", content)))
          .hasStatusOk();
    }

    @Test
    void takesAFileOfFiveMebibytesInABodyOfUpToEight() {
      // as large as an upload may be: it gets as far as being read
      String largest = base64(new byte[5 * 1024 * 1024]);
      assertThat(largest).hasSize(6_990_508);
      assertError(
          send(IMPORT + "/preview", uploadOf("a.csv", largest)),
          400,
          "INVALID_IMPORT_FILE",
          "CSV structure is invalid");
      // one byte more still fits the same length of text, and is refused as an upload
      assertError(
          send(IMPORT + "/preview", uploadOf("a.csv", "A".repeat(6_990_508))),
          400,
          "INVALID_UPLOAD",
          "The upload is invalid");
      assertError(
          send(IMPORT + "/preview", uploadOf("a.csv", largest + "AAAA")),
          400,
          "INVALID_REQUEST",
          INVALID);

      MvcTestResult tooLarge =
          send(IMPORT + "/preview", uploadOf("a.csv", "A".repeat(8 * 1024 * 1024)));
      assertThat(tooLarge).hasStatus(413);
      assertThat(tooLarge).bodyJson().extractingPath("$.error.code").isEqualTo("REQUEST_TOO_LARGE");
    }

    @Test
    void isTheAdministratorsAndTheBodyOfAnyoneElseIsNotLookedAt() {
      MvcTestResult guest =
          mvc.post()
              .uri(IMPORT + "/preview")
              .header("Origin", ORIGIN)
              .contentType(MediaType.APPLICATION_JSON)
              .content("{}")
              .exchange();
      assertThat(guest).hasStatus(401);

      UUID employee = identity.employee("dilnoza.kassa", "Dilnoza");
      identity.session(employee, OTHER_TOKEN, Duration.ofMinutes(1), Duration.ZERO);
      assertThat(send(mvc.post().uri(IMPORT + "/preview"), OTHER_TOKEN, "{}")).hasStatus(403);
      assertThat(
              send(
                  mvc.post().uri(IMPORT + "/preview"),
                  OTHER_TOKEN,
                  uploadOf("a.csv", base64(twoProducts().getBytes(StandardCharsets.UTF_8)))))
          .hasStatus(403);
      assertThat(
              jdbc.sql("SELECT count(*) FROM catalog_import_previews").query(Long.class).single())
          .isZero();
    }

    @Test
    void theSessionIsCheckedAgainBeforeTheFileIsRead() {
      identity.sync();
      AuthenticatedSession administrator =
          auth.authenticate(IdentityFixture.SESSION_TOKEN, Set.of(), false);
      auth.signOut(administrator);
      identity.sync();

      assertFailsWith(
          ErrorCode.UNAUTHENTICATED,
          () ->
              imports.review(
                  administrator, "a.csv", base64(twoProducts().getBytes(StandardCharsets.UTF_8))));
      // not even an upload that could never be read gets a different answer
      assertFailsWith(
          ErrorCode.UNAUTHENTICATED, () -> imports.review(administrator, "a.gif", "not base64"));
      assertFailsWith(ErrorCode.UNAUTHENTICATED, () -> imports.template(administrator));
      assertFailsWith(
          ErrorCode.UNAUTHENTICATED, () -> imports.apply(administrator, "x".repeat(43)));
    }
  }

  @Nested
  class Applying {

    @Test
    void savesEveryRowAndRecordsEachChange() {
      String token = reviewed(twoProducts());
      UUID preview = jdbc.sql("SELECT id FROM catalog_import_previews").query(UUID.class).single();
      Instant before = clock.instant().truncatedTo(ChronoUnit.MILLIS);

      MvcTestResult result = apply(token);

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      assertThat(JsonPath.<Object>read(body(result), "$"))
          .isEqualTo(json("{\"created\":1,\"updated\":1,\"total\":2}"));

      Map<String, Object> created = product("CH-002");
      UUID chocolate = (UUID) created.get("id");
      assertThat(created)
          .containsEntry("barcode", "478000111")
          .containsEntry("category_id", sweets)
          .containsEntry("name_ru", "Шоколад новый")
          .containsEntry("name_uz", "Shokolad yangi")
          .containsEntry("name_uzc", null)
          .containsEntry("name_en", null)
          .containsEntry("description_ru", null)
          .containsEntry("description_uz", null)
          .containsEntry("pack_type", "A")
          .containsEntry("pieces_per_box", 720)
          .containsEntry("blocks_per_box", 12)
          .containsEntry("pieces_per_block", 60)
          .containsEntry("image_url", null)
          .containsEntry("active", true)
          .containsEntry("units", "BOX,BLOCK")
          .containsEntry("version", 1);
      assertThat(((Timestamp) created.get("created_at")).toInstant())
          .isEqualTo(((Timestamp) created.get("updated_at")).toInstant())
          .isBetween(before, clock.instant());
      assertThat(prices(chocolate))
          .containsExactlyInAnyOrder(
              "A RETAIL BOX 190000",
              "A RETAIL BLOCK 16000",
              "A WHOLESALE BOX 180000",
              "A WHOLESALE BLOCK 15000");

      Map<String, Object> changed = product("WF-001");
      assertThat(changed)
          .containsEntry("id", wafers)
          // what the row says
          .containsEntry("category_id", sweets)
          .containsEntry("pieces_per_box", 48)
          .containsEntry("pack_type", "B")
          .containsEntry("version", 5)
          // what it leaves empty
          .containsEntry("barcode", "4780009998887")
          .containsEntry("name_ru", "Вафли")
          .containsEntry("name_uz", "Vafli")
          .containsEntry("name_uzc", "Вафли уз")
          .containsEntry("name_en", "Wafers")
          .containsEntry("units", "PIECE")
          // what a file cannot say
          .containsEntry("description_ru", "Описание")
          .containsEntry("description_uz", "Tavsif")
          .containsEntry("image_url", PHOTO)
          .containsEntry("active", false);
      assertThat(((Timestamp) changed.get("updated_at")).toInstant())
          .isBetween(before, clock.instant())
          .isAfter(((Timestamp) changed.get("created_at")).toInstant());
      // the piece prices the product had stay: the file has no column for them
      assertThat(prices(wafers))
          .containsExactlyInAnyOrder(
              "B RETAIL BOX 17000",
              "B RETAIL PIECE 300",
              "B WHOLESALE BOX 16500",
              "B WHOLESALE PIECE 280");
      catalog.verifyIntegrity();

      List<Map<String, Object>> audit =
          jdbc.sql(
                  """
                  SELECT action, entity_id, CAST(before AS text) AS before,
                      CAST(after AS text) AS after, actor_id, CAST(actor_role AS text) AS role,
                      entity_type, created_at
                  FROM audit_log ORDER BY action
                  """)
              .query()
              .listOfRows();
      assertThat(audit)
          .extracting(row -> row.get("action"))
          .containsExactly(
              "CATALOG_IMPORT_APPLIED",
              "CATALOG_PRODUCT_IMPORTED_CREATE",
              "CATALOG_PRODUCT_IMPORTED_UPDATE");
      assertThat(audit)
          .allSatisfy(row -> {
            assertThat(row).containsEntry("actor_id", admin).containsEntry("role", "ADMIN");
            assertThat(row).containsEntry("entity_type", "CATALOG");
            assertThat(((Timestamp) row.get("created_at")).toInstant())
                .isEqualTo(((Timestamp) changed.get("updated_at")).toInstant());
          });
      assertThat(audit.get(0)).containsEntry("entity_id", preview.toString());
      assertThat(audit.get(0).get("before")).isNull();
      assertThat(json((String) audit.get(0).get("after")))
          .isEqualTo(json("{\"created\":1,\"updated\":1,\"total\":2}"));
      assertThat(audit.get(1)).containsEntry("entity_id", chocolate.toString());
      assertThat(audit.get(1).get("before")).isNull();
      assertThat(json((String) audit.get(1).get("after")))
          .isEqualTo(
              json(
                  """
                  {"sku":"CH-002","version":1,"importPreviewId":"%s",
                   "prices":{"retail":{"BOX":"190000","BLOCK":"16000"},
                             "wholesale":{"BOX":"180000","BLOCK":"15000"}}}
                  """
                      .formatted(preview)));
      assertThat(audit.get(2)).containsEntry("entity_id", wafers.toString());
      assertThat(json((String) audit.get(2).get("before")))
          .isEqualTo(
              json(
                  """
                  {"sku":"WF-001","version":4,"packType":"B",
                   "prices":{"retail":{"BOX":"16000","PIECE":"300"},
                             "wholesale":{"BOX":"15000","PIECE":"280"}}}
                  """));
      assertThat(json((String) audit.get(2).get("after")))
          .isEqualTo(
              json(
                  """
                  {"sku":"WF-001","version":5,"importPreviewId":"%s",
                   "prices":{"retail":{"BOX":"17000","PIECE":"300"},
                             "wholesale":{"BOX":"16500","PIECE":"280"}}}
                  """
                      .formatted(preview)));

      Map<String, Object> applied =
          jdbc.sql(
                  "SELECT applied_at, CAST(result_json AS text) AS result"
                      + " FROM catalog_import_previews")
              .query()
              .singleRow();
      assertThat(((Timestamp) applied.get("applied_at")).toInstant())
          .isEqualTo(((Timestamp) changed.get("updated_at")).toInstant());
      assertThat(json((String) applied.get("result")))
          .isEqualTo(json("{\"created\":1,\"updated\":1,\"total\":2}"));
    }

    @Test
    void askedAgainAnswersTheSameAndChangesNothing() {
      String token = reviewed(twoProducts());
      assertThat(apply(token)).hasStatusOk();
      String state = everything();
      // the product has moved on since; a second apply must not notice
      jdbc.sql("UPDATE products SET version = version + 1").update();
      String moved = everything();
      assertThat(moved).isNotEqualTo(state);

      MvcTestResult again = apply(token);

      assertThat(again).hasStatusOk();
      assertThat(JsonPath.<Object>read(body(again), "$"))
          .isEqualTo(json("{\"created\":1,\"updated\":1,\"total\":2}"));
      assertThat(everything()).isEqualTo(moved);
    }

    @Test
    void aChangeOfPackTypeStartsThePackagesAndPricesAfresh() {
      String token =
          reviewed(
              csv(
                  "WF-001,,,,,%s,A,720,12,60,190000,16000,180000,15000,"
                      .formatted(wafersCategory)));

      assertThat(apply(token)).hasStatusOk();

      assertThat(product("WF-001"))
          .containsEntry("pack_type", "A")
          .containsEntry("pieces_per_box", 720)
          .containsEntry("blocks_per_box", 12)
          .containsEntry("pieces_per_block", 60)
          .containsEntry("units", "BOX,BLOCK")
          .containsEntry("version", 5);
      assertThat(prices(wafers))
          .containsExactlyInAnyOrder(
              "A RETAIL BOX 190000",
              "A RETAIL BLOCK 16000",
              "A WHOLESALE BOX 180000",
              "A WHOLESALE BLOCK 15000");
      catalog.verifyIntegrity();
    }

    @Test
    void whatTheFileDoesSayReplacesWhatIsStored() {
      String file =
          "sku,category_id,pack_type,pieces_per_box,retail_box_price_uzs,wholesale_box_price_uzs,"
              + "name_uz,name_ru,name_uzc,name_en,barcode,allowed_units,retail_piece_price_uzs,"
              + "wholesale_piece_price_uzs\n"
              + "WF-001,%s,B,60,16000,15000,Yangi vafli,Новые вафли,Янги вафли,New wafers,"
                  .formatted(wafersCategory)
              + "478111,BOX|PIECE,350,\n";

      assertThat(apply(reviewed(file))).hasStatusOk();

      assertThat(product("WF-001"))
          .containsEntry("name_uz", "Yangi vafli")
          .containsEntry("name_ru", "Новые вафли")
          .containsEntry("name_uzc", "Янги вафли")
          .containsEntry("name_en", "New wafers")
          .containsEntry("barcode", "478111")
          .containsEntry("units", "BOX,PIECE");
      // each price list on its own: one piece price set, the other kept
      assertThat(prices(wafers))
          .containsExactlyInAnyOrder(
              "B RETAIL BOX 16000",
              "B RETAIL PIECE 350",
              "B WHOLESALE BOX 15000",
              "B WHOLESALE PIECE 280");
    }

    @Test
    void aProductStoredBeforeTheChoiceOfPackagesGetsEveryPackageOfItsType() {
      jdbc.sql("UPDATE products SET allowed_units = NULL WHERE id = ?").param(wafers).update();

      assertThat(apply(reviewed(csv("WF-001,,,,,%s,B,60,,,16000,,15000,,".formatted(sweets)))))
          .hasStatusOk();

      assertThat(product("WF-001")).containsEntry("units", "BOX,PIECE");
    }

    @Test
    void isRefusedWholeWhenAProductIsNoLongerWhatWasReviewed() {
      String changedSince = reviewed(twoProducts());
      jdbc.sql("UPDATE products SET version = 5 WHERE id = ?").param(wafers).update();
      String createdSince =
          reviewed(csv("CH-009,Shokolad,,,,%s,B,60,,,16000,,15000,,".formatted(sweets)));
      catalog.typeB("CH-009", sweets).create();
      UUID toffee = catalog.typeB("TF-001", sweets).create();
      String deletedSince = reviewed(csv("TF-001,,,,,%s,B,60,,,16000,,15000,,".formatted(sweets)));
      jdbc.sql("DELETE FROM product_prices WHERE product_id = ?").param(toffee).update();
      jdbc.sql("DELETE FROM products WHERE id = ?").param(toffee).update();
      String state = everything();

      for (String token : List.of(changedSince, createdSince, deletedSince, changedSince)) {
        assertError(
            apply(token),
            409,
            "IMPORT_CONFLICT",
            "Products changed after the preview; review a new preview");
      }
      // not even the rows that were still fine
      assertThat(everything()).isEqualTo(state);
      assertThat(
              jdbc.sql("SELECT count(*) FROM products WHERE sku = 'CH-002'")
                  .query(Long.class)
                  .single())
          .isZero();
    }

    @Test
    void isRefusedWhenACategoryIsGone() {
      UUID seasonal = catalog.category("Сезонное", 30);
      String token =
          reviewed(csv("CH-009,Shokolad,,,,%s,B,60,,,16000,,15000,,".formatted(seasonal)));
      jdbc.sql("DELETE FROM categories WHERE id = ?").param(seasonal).update();
      String state = everything();

      assertError(apply(token), 400, "CATEGORY_NOT_FOUND", "An imported category no longer exists");
      assertThat(everything()).isEqualTo(state);
    }

    @Test
    void isRefusedWhenACustomersPersonalPriceWouldNoLongerFit() {
      UUID customer = identity.customerId(identity.customer("+998901234567", "Aziz"));
      String toTypeA =
          reviewed(csv("WF-001,,,,,%s,A,720,12,60,190000,16000,180000,15000,".formatted(sweets)));
      String toHugeBoxes =
          reviewed(csv("WF-001,,,,,%s,B,60000,,,50000,,50000,,".formatted(sweets)));
      String harmless = reviewed(csv("WF-001,,,,,%s,B,48,,,17000,,16500,,".formatted(sweets)));
      catalog.personalPrice(customer, wafers, "B", "BOX", 14_000);
      String state = everything();

      assertError(
          apply(toTypeA),
          409,
          "OVERRIDE_INCOMPATIBLE",
          "Remove incompatible customer prices before changing the packaging type");
      assertError(
          apply(toHugeBoxes),
          409,
          "OVERRIDE_INCOMPATIBLE",
          "Existing customer prices are incompatible with this package size");
      assertThat(everything()).isEqualTo(state);
      // the agreement stands, and an import that respects it goes through
      assertThat(apply(harmless)).hasStatusOk();
      assertThat(
              jdbc.sql("SELECT special_price_uzs FROM customer_price_overrides")
                  .query(Long.class)
                  .single())
          .isEqualTo(14_000);
    }

    @Test
    void asksForAnUzbekNameWhenANameWouldChangeWithoutOne() {
      // a product from before the rule, reviewed with its names left alone
      UUID old = catalog.typeB("OLD-1", sweets).names("Старый товар", "").create();
      String token = reviewed(csv("OLD-1,,,,,%s,B,60,,,16000,,15000,,".formatted(sweets)));
      // its name is then changed without the version moving
      jdbc.sql("UPDATE products SET name_ru = 'Другой товар' WHERE id = ?").param(old).update();

      assertError(
          apply(token),
          400,
          "UZ_NAME_REQUIRED",
          "An Uzbek Latin name is required when importing new or changed names");
      assertThat(product("OLD-1"))
          .containsEntry("name_ru", "Другой товар")
          .containsEntry("version", 1);
    }

    @Test
    void aReviewCanBeAppliedForAQuarterOfAnHourAndNotAMomentLonger() {
      String late = reviewed(twoProducts());
      String inTime =
          reviewed(csv("CH-009,Shokolad,,,,%s,B,60,,,16000,,15000,,".formatted(sweets)));
      clock.advance(Duration.ofMinutes(14).plusSeconds(58));

      assertThat(apply(inTime)).hasStatusOk();

      clock.advance(Duration.ofSeconds(2));
      assertError(
          apply(late),
          409,
          "IMPORT_EXPIRED",
          "The preview expired; upload and review the file again");
      assertThat(product("WF-001")).containsEntry("version", 4);
      // nor is an old review remembered as applied for ever
      assertError(
          apply(inTime),
          409,
          "IMPORT_EXPIRED",
          "The preview expired; upload and review the file again");
    }

    @Test
    void expiresAtTheVeryMomentItSays() {
      Instant moment = Instant.now().truncatedTo(ChronoUnit.MILLIS);
      String rows =
          """
          [{"sku":"CH-002","categoryId":"%s","nameRu":"","nameUz":"Shokolad","nameUzc":null,
            "nameEn":null,"packType":"B","piecesPerBox":60,"blocksPerBox":null,
            "piecesPerBlock":null,"prices":{"retail":{"BOX":"16000"},"wholesale":{"BOX":"15000"}},
            "expectedVersion":null}]
          """
              .formatted(sweets);
      storeReview("e".repeat(43), rows, admin, moment);
      storeReview("l".repeat(43), rows.replace("CH-002", "CH-003"), admin, moment.plusMillis(1));
      clock.holdAt(moment);

      assertError(
          apply("e".repeat(43)),
          409,
          "IMPORT_EXPIRED",
          "The preview expired; upload and review the file again");
      // a millisecond of life is enough
      assertThat(apply("l".repeat(43))).hasStatusOk();
    }

    @Test
    void aTokenIsGoodOnlyForWhoReviewedAndOnlyUntilTheySignInAnew() {
      String token = reviewed(twoProducts());
      String notFound = "The catalog record was not found";

      assertError(apply("x".repeat(43)), 404, "NOT_FOUND", notFound);

      // a review made by somebody else, should there ever be another administrator
      UUID employee = identity.employee("dilnoza.kassa", "Dilnoza");
      storeReview("s".repeat(43), "[7]", employee, Instant.now().plusSeconds(600));
      assertError(apply("s".repeat(43)), 404, "NOT_FOUND", notFound);

      // the same administrator after a password change: every session and review from before
      // it is void
      String anew = "n".repeat(43);
      jdbc.sql("UPDATE users SET credential_version = 2 WHERE id = ?").param(admin).update();
      Instant now = Instant.now();
      jdbc.sql(
              """
              INSERT INTO auth_sessions (token_hash, csrf_token, user_id, credential_version,
                  created_at, last_seen_at, expires_at)
              VALUES (?, ?, ?, 2, ?, ?, ?)
              """)
          .params(
              Tokens.sha256(anew),
              IdentityFixture.CSRF_TOKEN,
              admin,
              Timestamp.from(now.minusSeconds(60)),
              Timestamp.from(now.minusSeconds(1)),
              Timestamp.from(now.plusSeconds(3600)))
          .update();
      identity.sync();
      assertError(
          send(mvc.post().uri(IMPORT + "/apply"), anew, tokenBody(token)),
          404,
          "NOT_FOUND",
          notFound);
      assertThat(product("WF-001")).containsEntry("version", 4);
    }

    @Test
    void refusesABodyThatIsNotExactlyAToken() {
      String token = reviewed(twoProducts());
      List<String> broken =
          List.of(
              "{}",
              "{\"previewToken\":null}",
              "{\"previewToken\":7}",
              "{\"previewToken\":\"\"}",
              "{\"previewToken\":\"%s\"}".formatted(token.substring(1)),
              "{\"previewToken\":\"%s\"}".formatted(token + "a"),
              "{\"previewToken\":\"%s\"}".formatted(token.substring(1) + "+"),
              "{\"previewToken\":\"%s\",\"force\":true}".formatted(token),
              "{\"token\":\"%s\"}".formatted(token),
              "[\"%s\"]".formatted(token));
      for (String body : broken) {
        assertError(send(IMPORT + "/apply", body), 400, "INVALID_REQUEST", INVALID);
      }
      assertError(
          send(IMPORT + "/apply?confirm=1", tokenBody(token)), 400, "INVALID_REQUEST", INVALID);
      assertThat(product("WF-001")).containsEntry("version", 4);
      assertFailsWith(
          ErrorCode.INVALID_REQUEST,
          () ->
              imports.apply(
                  auth.authenticate(IdentityFixture.SESSION_TOKEN, Set.of(), false), "short"));
    }

    @Test
    void isTheAdministratorsAlone() {
      String token = reviewed(twoProducts());

      MvcTestResult guest =
          mvc.post()
              .uri(IMPORT + "/apply")
              .header("Origin", ORIGIN)
              .contentType(MediaType.APPLICATION_JSON)
              .content(tokenBody(token))
              .exchange();
      assertThat(guest).hasStatus(401);
      UUID employee = identity.employee("dilnoza.kassa", "Dilnoza");
      identity.session(employee, OTHER_TOKEN, Duration.ofMinutes(1), Duration.ZERO);
      assertThat(send(mvc.post().uri(IMPORT + "/apply"), OTHER_TOKEN, tokenBody(token)))
          .hasStatus(403);
      assertThat(send(mvc.post().uri(IMPORT + "/apply"), OTHER_TOKEN, "{}")).hasStatus(403);
      assertThat(product("WF-001")).containsEntry("version", 4);
    }

    @Test
    void appliesAReviewTheSystemBeingReplacedStored() {
      String token = "o".repeat(43);
      // the rows exactly as that system writes them
      String rows =
          """
          [{"sku":"CH-002","barcode":"478000111","categoryId":"%s","nameRu":"","nameUz":"Shokolad",
            "nameUzc":null,"nameEn":null,"packType":"A","piecesPerBox":720,"blocksPerBox":12,
            "piecesPerBlock":60,"prices":{"retail":{"BOX":"190000","BLOCK":"16000"},
            "wholesale":{"BOX":"180000","BLOCK":"15000"}},"expectedVersion":null},
           {"sku":"WF-001","categoryId":"%s","nameRu":"Вафли","nameUz":"Vafli",
            "nameUzc":"Вафли уз","nameEn":"Wafers","allowedUnits":["BOX"],"packType":"B",
            "piecesPerBox":48,"blocksPerBox":null,"piecesPerBlock":null,
            "prices":{"retail":{"BOX":"17000"},"wholesale":{"BOX":"16500","PIECE":"290"}},
            "expectedVersion":4}]
          """
              .formatted(sweets, sweets);
      storeReview(token, rows);

      MvcTestResult result = apply(token);

      assertThat(result).hasStatusOk();
      assertThat(JsonPath.<Object>read(body(result), "$"))
          .isEqualTo(json("{\"created\":1,\"updated\":1,\"total\":2}"));
      assertThat(product("CH-002"))
          .containsEntry("name_uz", "Shokolad")
          .containsEntry("version", 1);
      assertThat(product("WF-001")).containsEntry("units", "BOX").containsEntry("version", 5);
      assertThat(prices(wafers))
          .containsExactlyInAnyOrder(
              "B RETAIL BOX 17000",
              "B RETAIL PIECE 300",
              "B WHOLESALE BOX 16500",
              "B WHOLESALE PIECE 290");
    }

    @Test
    void refusesAStoredReviewThatIsNotOne() {
      String valid =
          """
          {"sku":"CH-002","categoryId":"%s","nameRu":"","nameUz":"Shokolad","nameUzc":null,
           "nameEn":null,"packType":"B","piecesPerBox":60,"blocksPerBox":null,
           "piecesPerBlock":null,"prices":{"retail":{"BOX":"16000"},"wholesale":{"BOX":"15000"}},
           "expectedVersion":null}
          """
              .formatted(sweets);
      List<String> broken =
          List.of(
              "[7]",
              "[null]",
              "[{}]",
              "[" + valid.replace("\"CH-002\"", "\"\"") + "]",
              "[" + valid.replace("\"CH-002\"", "7") + "]",
              "[" + valid.replace(sweets.toString(), "sweets") + "]",
              "[" + valid.replace("\"B\"", "\"C\"") + "]",
              "[" + valid.replace("\"piecesPerBox\":60", "\"piecesPerBox\":\"60\"") + "]",
              "[" + valid.replace("\"piecesPerBox\":60", "\"piecesPerBox\":0") + "]",
              "[" + valid.replace("\"16000\"", "16000") + "]",
              "[" + valid.replace("\"16000\"", "\"1.6e4\"") + "]",
              "[" + valid.replace("\"16000\"", "\"29\"") + "]",
              "[" + valid.replace("\"retail\":{\"BOX\"", "\"retail\":{\"CRATE\"") + "]",
              "[" + valid.replace("\"wholesale\":{\"BOX\":\"15000\"}", "\"wholesale\":null") + "]",
              "[" + valid.replace("\"expectedVersion\":null", "\"expectedVersion\":0") + "]",
              "[" + valid.replace("\"nameEn\":null", "\"nameEn\":7") + "]",
              "[" + valid.replace("\"nameEn\":null", "\"allowedUnits\":[\"BLOCK\"]") + "]");
      int n = 0;
      for (String rows : broken) {
        String token = "%043d".formatted(n++);
        storeReview(token, rows);
        assertThat(apply(token))
            .as(rows)
            .hasStatus(400)
            .bodyJson()
            .extractingPath("$.error.code")
            .isEqualTo("INVALID_IMPORT");
      }
      assertError(
          apply("%043d".formatted(0)),
          400,
          "INVALID_IMPORT",
          "The reviewed import can no longer be applied; upload the file again");
      assertThat(jdbc.sql("SELECT count(*) FROM products").query(Long.class).single()).isEqualTo(1);
      // and the row those were made from is a valid one
      storeReview("v".repeat(43), "[" + valid + "]");
      assertThat(apply("v".repeat(43))).hasStatusOk();
    }

    @Test
    void importsTwoThousandProductsAtOnce() {
      String lines =
          IntStream.rangeClosed(1, 1999)
              .mapToObj(
                  n -> "N-%04d,Mahsulot %d,,,,%s,B,60,,,16000,,15000,,".formatted(n, n, sweets))
              .collect(Collectors.joining("\r\n"));
      String file = csv(lines, "WF-001,,,,,%s,B,48,,,17000,,16500,,".formatted(sweets));

      MvcTestResult result = apply(reviewed(file));

      assertThat(JsonPath.<Object>read(body(result), "$"))
          .isEqualTo(json("{\"created\":1999,\"updated\":1,\"total\":2000}"));
      assertThat(jdbc.sql("SELECT count(*) FROM products").query(Long.class).single())
          .isEqualTo(2000);
      assertThat(jdbc.sql("SELECT count(*) FROM product_prices").query(Long.class).single())
          .isEqualTo(1999 * 2 + 4);
      assertThat(jdbc.sql("SELECT count(*) FROM audit_log").query(Long.class).single())
          .isEqualTo(2001);
      assertThat(product("N-1999")).containsEntry("name_uz", "Mahsulot 1999");
      catalog.verifyIntegrity();
    }

    @Test
    void aLargeImportTellsTheDatabaseHowLargeItsTablesNowAre() {
      // The database plans its own check of prices by what it believes the tables hold. That
      // belief is not undone with a transaction, so this test first sets it itself, and holds
      // the lock that keeps the database's own housekeeping away from both tables until it ends.
      for (String table : List.of("products", "product_prices")) {
        jdbc.sql("LOCK TABLE " + table + " IN SHARE UPDATE EXCLUSIVE MODE").update();
        jdbc.sql("ANALYZE " + table).update();
      }
      assertThat(believedRows("products")).isEqualTo(1);
      assertThat(believedRows("product_prices")).isEqualTo(4);

      assertThat(apply(reviewed(newProducts(1, 99)))).hasStatusOk();
      assertThat(believedRows("products")).isEqualTo(1);
      assertThat(believedRows("product_prices")).isEqualTo(4);

      assertThat(apply(reviewed(newProducts(100, 199)))).hasStatusOk();
      assertThat(believedRows("products")).isEqualTo(1 + 199);
      assertThat(believedRows("product_prices")).isEqualTo(4 + 199 * 2);
    }

    @Test
    void aProductTheDatabaseDoesNotUpdateEndsTheImport() {
      String token = reviewed(twoProducts());
      // as when another change reached the row between this import's look and its write
      jdbc.sql(
              """
              CREATE FUNCTION skip_for_the_test() RETURNS trigger LANGUAGE plpgsql AS $$
              BEGIN RETURN NULL; END $$
              """)
          .update();
      jdbc.sql(
              "CREATE TRIGGER skip_for_the_test BEFORE UPDATE ON products"
                  + " FOR EACH ROW EXECUTE FUNCTION skip_for_the_test()")
          .update();

      assertError(apply(token), 409, "IMPORT_CONFLICT", "Products changed after the preview");
    }

    @Test
    void aProductCreatedWhileTheImportIsWrittenEndsTheImport() {
      String token = reviewed(twoProducts());
      jdbc.sql(
              """
              CREATE FUNCTION taken_for_the_test() RETURNS trigger LANGUAGE plpgsql AS $$
              BEGIN RAISE unique_violation USING MESSAGE = 'products_sku_key'; END $$
              """)
          .update();
      jdbc.sql(
              "CREATE TRIGGER taken_for_the_test BEFORE INSERT ON products"
                  + " FOR EACH ROW EXECUTE FUNCTION taken_for_the_test()")
          .update();

      // Nothing of the database is read after this: the failure ended the test's transaction.
      assertError(
          apply(token),
          409,
          "IMPORT_CONFLICT",
          "Products changed after the preview; review a new preview");
    }
  }

  // ----- helpers -----

  private static String csv(String... lines) {
    return "\uFEFF" + COLUMNS + "\r\n" + String.join("\r\n", lines) + "\r\n";
  }

  private void assertFileRefused(String filename, String text, String why) {
    assertError(
        preview(filename, text.getBytes(StandardCharsets.UTF_8)), 400, "INVALID_IMPORT_FILE", why);
  }

  private String productLine(UUID id) {
    return jdbc.sql(
            "SELECT name_ru || '|' || name_uz || '|' || category_id || '|' || pieces_per_box"
                + " || '|' || version || '|' || active FROM products WHERE id = ?")
        .param(id)
        .query(String.class)
        .single();
  }

  private String newProducts(int from, int to) {
    return csv(
        IntStream.rangeClosed(from, to)
            .mapToObj(n -> "N-%04d,Mahsulot %d,,,,%s,B,60,,,16000,,15000,,".formatted(n, n, sweets))
            .collect(Collectors.joining("\r\n")));
  }

  private double believedRows(String table) {
    return jdbc.sql("SELECT reltuples FROM pg_class WHERE relname = ?")
        .param(table)
        .query(Double.class)
        .single();
  }

  private static String tokenBody(String token) {
    return "{\"previewToken\":\"%s\"}".formatted(token);
  }

  /** A review as if made a minute ago by this test's administrator, holding these rows. */
  private void storeReview(String token, String rowsJson) {
    storeReview(token, rowsJson, admin, Instant.now().plusSeconds(840));
  }

  private void storeReview(String token, String rowsJson, UUID reviewer, Instant expiresAt) {
    jdbc.sql(
            """
            INSERT INTO catalog_import_previews (token_hash, actor_user_id, credential_version,
                source_hash, rows_json, created_at, expires_at)
            VALUES (?, ?, 1, ?, CAST(? AS jsonb), ?, ?)
            """)
        .params(
            Tokens.sha256(token),
            reviewer,
            "0".repeat(64),
            rowsJson,
            Timestamp.from(expiresAt.minusSeconds(900)),
            Timestamp.from(expiresAt))
        .update();
  }

  private Map<String, Object> product(String sku) {
    return jdbc.sql(
            """
            SELECT id, barcode, category_id, name_ru, name_uz, name_uzc, name_en, description_ru,
                description_uz, CAST(pack_type AS text) AS pack_type, pieces_per_box,
                blocks_per_box, pieces_per_block, image_url, active, version, created_at,
                updated_at, array_to_string(allowed_units, ',') AS units
            FROM products WHERE sku = ?
            """)
        .param(sku)
        .query()
        .singleRow();
  }

  private List<String> prices(UUID product) {
    return jdbc.sql(
            "SELECT pack_type || ' ' || tier || ' ' || unit || ' ' || price_uzs"
                + " FROM product_prices WHERE product_id = ?")
        .param(product)
        .query(String.class)
        .list();
  }

  /** Everything an import may touch, as one text: to show that nothing of it changed. */
  private String everything() {
    return String.join(
        "\n",
        jdbc.sql(
                """
                SELECT 'product ' || sku || ' ' || version || ' ' || name_ru || ' ' || category_id
                    || ' ' || pieces_per_box || ' ' || updated_at FROM products
                UNION ALL SELECT 'price ' || product_id || tier || unit || price_uzs
                    FROM product_prices
                UNION ALL SELECT 'audit ' || action || entity_id FROM audit_log
                UNION ALL SELECT 'preview ' || token_hash || coalesce(CAST(applied_at AS text), '-')
                    FROM catalog_import_previews
                ORDER BY 1
                """)
            .query(String.class)
            .list());
  }

  private MvcTestResult preview(String filename, byte[] file) {
    return send(IMPORT + "/preview", uploadOf(filename, base64(file)));
  }

  private String reviewed(String file) {
    MvcTestResult result = preview("products.csv", file.getBytes(StandardCharsets.UTF_8));
    assertThat(result).hasStatusOk();
    return JsonPath.read(body(result), "$.previewToken");
  }

  private MvcTestResult apply(String token) {
    return send(IMPORT + "/apply", tokenBody(token));
  }

  private static String uploadOf(String filename, String contentBase64) {
    return "{\"filename\":\"%s\",\"contentBase64\":\"%s\"}".formatted(filename, contentBase64);
  }

  private static String base64(byte[] file) {
    return Base64.getEncoder().encodeToString(file);
  }

  private static Object json(String text) {
    return JSON.readValue(text, Object.class);
  }

  private static String sha256(byte[] file) {
    try {
      return java.util.HexFormat.of()
          .formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(file));
    } catch (java.security.NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  private MvcTestResult get(String uri, String token) {
    return mvc.get().uri(uri).cookie(new Cookie(SESSION_COOKIE, token)).exchange();
  }

  private MvcTestResult send(String uri, String body) {
    return send(mvc.post().uri(uri), IdentityFixture.SESSION_TOKEN, body);
  }

  private MvcTestResult send(
      MockMvcTester.MockMvcRequestBuilder request, String token, String body) {
    MvcTestResult result =
        request
            .header("Origin", ORIGIN)
            .contentType(MediaType.APPLICATION_JSON)
            .cookie(new Cookie(SESSION_COOKIE, token))
            .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
            .content(body)
            .exchange();
    identity.sync();
    return result;
  }
}
