package uz.obo.platform.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.ApiResults.assertError;
import static uz.obo.platform.testing.ApiResults.body;
import static uz.obo.platform.testing.Failures.assertFailsWith;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import uz.obo.platform.catalog.application.CatalogManagementService;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.identity.application.AuthService;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.testing.CatalogFixture;
import uz.obo.platform.testing.IdentityFixture;
import uz.obo.platform.testing.Pictures;

/**
 * Uploading a product's picture and serving it, end to end against PostgreSQL and a real directory
 * of image files.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ProductImageApiIT {

  private static final Path MEDIA = temporaryDirectory();
  private static final String ORIGIN = "https://shop.test";
  private static final String SESSION_COOKIE = "__Host-obo_session";
  private static final String OTHER_TOKEN = "t".repeat(43);
  private static final String INVALID = "The request is invalid";
  private static final String KEEP_FOR_GOOD = "public, max-age=31536000, immutable";
  private static final JsonMapper JSON = JsonMapper.builder().build();

  /** Set the way an installation sets it, so the tests also prove the setting is wired up. */
  @DynamicPropertySource
  static void installation(DynamicPropertyRegistry registry) {
    registry.add("OBO_MEDIA_LOCAL_ROOT", MEDIA::toString);
  }

  @Autowired MockMvcTester mvc;
  @Autowired JdbcClient jdbc;
  @Autowired EntityManager entityManager;
  @Autowired CatalogManagementService management;
  @Autowired AuthService auth;

  IdentityFixture identity;
  CatalogFixture catalog;
  UUID admin;
  UUID wafers;

  @BeforeEach
  void anAdministratorAndAProduct() throws IOException {
    try (Stream<Path> files = Files.list(MEDIA)) {
      for (Path file : files.toList()) {
        Files.delete(file);
      }
    }
    identity = new IdentityFixture(jdbc, entityManager);
    catalog = new CatalogFixture(jdbc);
    admin = identity.admin("owner");
    identity.liveSession(admin);
    wafers = catalog.typeB("WF-001", catalog.category("Вафли", 10)).create();
    // A version that is not where every product starts, so a test cannot pass by luck.
    jdbc.sql("UPDATE products SET version = 4 WHERE id = ?").param(wafers).update();
  }

  @Nested
  class Uploading {

    @Test
    void storesTheReEncodedPictureAndMakesItTheProducts() throws IOException {
      MvcTestResult result = upload(wafers, "Vafli rasmi.JPG", Pictures.jpeg(300, 200), 4);

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      Map<String, Object> product = JsonPath.read(body(result), "$.product");
      String url = (String) product.get("imageUrl");
      assertThat(url)
          .matches(
              "/api/media/[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}\\.webp");
      assertThat(product).containsEntry("id", wafers.toString()).containsEntry("version", 5);
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$")).containsOnlyKeys("product");

      String key = url.substring("/api/media/".length());
      assertThat(storedFiles()).containsExactly(key);
      byte[] file = Files.readAllBytes(MEDIA.resolve(key));
      BufferedImage picture = Pictures.read(file);
      assertThat(picture.getWidth()).isEqualTo(300);
      assertThat(picture.getHeight()).isEqualTo(200);
      assertThat(new String(file, 8, 4, StandardCharsets.US_ASCII)).isEqualTo("WEBP");

      assertThat(
              jdbc.sql(
                      "SELECT url || '|' || mime_type || '|' || size_bytes || '|' || sort_order"
                          + " FROM product_images WHERE product_id = ?")
                  .param(wafers)
                  .query(String.class)
                  .list())
          .containsExactly(url + "|image/webp|" + file.length + "|0");
      assertThat(
              jdbc.sql("SELECT image_url || '|' || version FROM products WHERE id = ?")
                  .param(wafers)
                  .query(String.class)
                  .single())
          .isEqualTo(url + "|5");

      Map<String, Object> audit =
          jdbc.sql(
                  """
                  SELECT actor_id, actor_role::text AS actor_role, action, entity_type, entity_id,
                      before::text AS before, after::text AS after
                  FROM audit_log
                  """)
              .query()
              .singleRow();
      assertThat(audit)
          .containsEntry("actor_id", admin)
          .containsEntry("actor_role", "ADMIN")
          .containsEntry("action", "CATALOG_IMAGE_REPLACED")
          .containsEntry("entity_type", "CATALOG")
          .containsEntry("entity_id", wafers.toString());
      assertThat(readJson((String) audit.get("before")))
          .containsExactlyInAnyOrderEntriesOf(mapOf("imageUrl", null, "version", 4));
      assertThat(readJson((String) audit.get("after")))
          .containsExactlyInAnyOrderEntriesOf(mapOf("imageUrl", url, "version", 5));
    }

    @Test
    void theShopShowsThePictureAndServesItToAnyone() throws IOException {
      String url =
          JsonPath.read(
              body(upload(wafers, "a.png", Pictures.png(120, 80, true), 4)), "$.product.imageUrl");

      assertThat(mvc.get().uri("/api/products/" + wafers))
          .bodyJson()
          .extractingPath("$.item.imageUrl")
          .isEqualTo(url);
      MvcTestResult photo = mvc.get().uri(url).exchange();

      assertThat(photo).hasStatusOk().hasContentType("image/webp");
      assertThat(photo.getResponse().getHeaders("Cache-Control")).containsExactly(KEEP_FOR_GOOD);
      assertThat(photo.getResponse().getHeader("Content-Disposition")).isEqualTo("inline");
      assertThat(photo.getResponse().getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
      assertThat(photo.getResponse().getContentAsByteArray())
          .isEqualTo(Files.readAllBytes(MEDIA.resolve(url.substring("/api/media/".length()))));
    }

    @Test
    void theNextUploadTakesThePlaceOfTheFirstWhoseFileIsKept() {
      String first =
          JsonPath.read(
              body(upload(wafers, "a.jpg", Pictures.jpeg(60, 40), 4)), "$.product.imageUrl");

      MvcTestResult result = upload(wafers, "b.webp", Pictures.webp(80, 60), 5);

      assertThat(result).hasStatusOk();
      String second = JsonPath.read(body(result), "$.product.imageUrl");
      assertThat(second).isNotEqualTo(first);
      assertThat(result).bodyJson().extractingPath("$.product.version").isEqualTo(6);
      long size = MEDIA.resolve(second.substring("/api/media/".length())).toFile().length();
      long firstSize = MEDIA.resolve(first.substring("/api/media/".length())).toFile().length();
      assertThat(size).isNotEqualTo(firstSize);
      assertThat(
              jdbc.sql("SELECT url || '|' || mime_type || '|' || size_bytes FROM product_images")
                  .query(String.class)
                  .list())
          .containsExactly(second + "|image/webp|" + size);
      // whoever still has the old address keeps getting the old picture
      assertThat(storedFiles()).hasSize(2);
      assertThat(mvc.get().uri(first)).hasStatusOk();
      assertThat(count("audit_log")).isEqualTo(2);
    }

    @Test
    void turnsAPhoneCameraPhotoUprightAndFitsALargeOne() throws IOException {
      String url =
          JsonPath.read(
              body(upload(wafers, "IMG_0001.jpeg", Pictures.jpegHeld(6, 2400, 1200), 4)),
              "$.product.imageUrl");

      BufferedImage stored =
          Pictures.read(Files.readAllBytes(MEDIA.resolve(url.substring("/api/media/".length()))));

      assertThat(stored.getWidth()).isEqualTo(1000);
      assertThat(stored.getHeight()).isEqualTo(2000);
      assertThat(Pictures.corners(stored)).isEqualTo("blue red green white");
    }

    @Test
    void whoeverUploadsOnAnOldVersionIsToldToReloadAndNothingIsKept() {
      assertError(
          upload(wafers, "a.jpg", Pictures.jpeg(60, 40), 3),
          409,
          "VERSION_CONFLICT",
          "The catalog record changed; reload it before saving");
      assertError(
          upload(wafers, "a.jpg", Pictures.jpeg(60, 40), 5),
          409,
          "VERSION_CONFLICT",
          "The catalog record changed; reload it before saving");

      assertThat(storedFiles()).isEmpty();
      assertThat(count("product_images")).isZero();
      assertThat(count("audit_log")).isZero();
      assertThat(jdbc.sql("SELECT version FROM products").query(Integer.class).single())
          .isEqualTo(4);
    }

    @Test
    void anUnknownProductKeepsNothing() {
      assertError(
          upload(UUID.randomUUID(), "a.jpg", Pictures.jpeg(60, 40), 4),
          404,
          "NOT_FOUND",
          "The catalog record was not found");
      assertThat(storedFiles()).isEmpty();
    }

    @Test
    void keepsThePhotoWhenItCannotKnowWhetherTheProductWasSaved() {
      // A failure that is no answer of the application: the database refusing for a reason of
      // its own. After such a failure the change may have been saved, so the file must stay.
      jdbc.sql(
              """
              CREATE FUNCTION fail_for_the_test() RETURNS trigger LANGUAGE plpgsql AS $$
              BEGIN RAISE EXCEPTION 'storage of the database is failing'; END $$
              """)
          .update();
      jdbc.sql(
              "CREATE TRIGGER fail_for_the_test BEFORE INSERT ON product_images"
                  + " FOR EACH ROW EXECUTE FUNCTION fail_for_the_test()")
          .update();

      MvcTestResult result = upload(wafers, "a.jpg", Pictures.jpeg(60, 40), 4);

      // Nothing of the database is read after this: the failure ended the test's transaction.
      assertThat(result).hasStatus(500);
      assertThat(result).bodyJson().extractingPath("$.error.code").isEqualTo("INTERNAL_ERROR");
      assertThat(storedFiles()).hasSize(1);
    }

    @Test
    void refusesWhatIsNotAPictureWhateverItIsCalled() {
      byte[] page = "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8);
      byte[] cut = Arrays.copyOf(Pictures.jpeg(300, 200), 400);

      for (byte[] file : List.of(page, cut)) {
        assertError(
            upload(wafers, "photo.jpg", file, 4),
            400,
            "INVALID_IMAGE",
            "The image content is invalid or exceeds its limits");
      }
      assertError(
          upload(wafers, "photo.gif", Pictures.jpeg(60, 40), 4),
          400,
          "INVALID_IMAGE",
          "Only JPEG, PNG and WebP images are supported");
      assertError(
          send(wafers, "{\"filename\":\"a.jpg\",\"contentBase64\":\"AQI\",\"version\":4}"),
          400,
          "INVALID_UPLOAD",
          "The upload is invalid");
      assertError(
          send(wafers, "{\"filename\":\"dir/a.jpg\",\"contentBase64\":\"AQID\",\"version\":4}"),
          400,
          "INVALID_UPLOAD",
          "The upload is invalid");
      assertThat(storedFiles()).isEmpty();
      assertThat(jdbc.sql("SELECT version FROM products").query(Integer.class).single())
          .isEqualTo(4);
    }

    @Test
    void refusesABodyThatIsNotExactlyAnUpload() {
      String content = Pictures.base64(Pictures.jpeg(60, 40));
      List<String> broken =
          List.of(
              "{}",
              "{\"filename\":\"a.jpg\",\"contentBase64\":\"%s\"}".formatted(content),
              "{\"filename\":\"a.jpg\",\"version\":4}",
              "{\"contentBase64\":\"%s\",\"version\":4}".formatted(content),
              "{\"filename\":\"a.jpg\",\"contentBase64\":\"%s\",\"version\":4,\"alt\":\"x\"}"
                  .formatted(content),
              "{\"filename\":\"\",\"contentBase64\":\"%s\",\"version\":4}".formatted(content),
              "{\"filename\":\"%s\",\"contentBase64\":\"%s\",\"version\":4}"
                  .formatted("x".repeat(157) + ".jpg", content),
              "{\"filename\":7,\"contentBase64\":\"%s\",\"version\":4}".formatted(content),
              "{\"filename\":\"a.jpg\",\"contentBase64\":\"\",\"version\":4}",
              "{\"filename\":\"a.jpg\",\"contentBase64\":null,\"version\":4}",
              "{\"filename\":\"a.jpg\",\"contentBase64\":\"%s\",\"version\":0}".formatted(content),
              "{\"filename\":\"a.jpg\",\"contentBase64\":\"%s\",\"version\":\"4\"}"
                  .formatted(content),
              "{\"filename\":\"a.jpg\",\"contentBase64\":\"%s\",\"version\":4.5}"
                  .formatted(content),
              "[]");
      for (String body : broken) {
        assertError(send(wafers, body), 400, "INVALID_REQUEST", INVALID);
      }
      String upload =
          "{\"filename\":\"a.jpg\",\"contentBase64\":\"%s\",\"version\":4}".formatted(content);
      assertError(
          send(
              mvc.post().uri("/api/admin/products/WF-001/image"),
              IdentityFixture.SESSION_TOKEN,
              upload),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertError(
          send(
              mvc.post().uri("/api/admin/products/" + wafers + "/image?replace=1"),
              IdentityFixture.SESSION_TOKEN,
              upload),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertThat(storedFiles()).isEmpty();
    }

    @Test
    void takesAFileOfFiveMebibytesInABodyOfUpToEight() {
      // Not a picture, but exactly as large as an upload may be: it gets as far as being looked at.
      String largest = Pictures.base64(new byte[5 * 1024 * 1024]);
      assertThat(largest).hasSize(6_990_508);
      assertError(
          send(wafers, uploadOf(largest)),
          400,
          "INVALID_IMAGE",
          "The image content is invalid or exceeds its limits");
      // One byte more still fits the same length of text, and is refused as an upload.
      assertError(
          send(wafers, uploadOf("A".repeat(6_990_508))),
          400,
          "INVALID_UPLOAD",
          "The upload is invalid");
      assertError(send(wafers, uploadOf(largest + "AAAA")), 400, "INVALID_REQUEST", INVALID);

      MvcTestResult tooLarge = send(wafers, uploadOf("A".repeat(8 * 1024 * 1024)));
      assertThat(tooLarge).hasStatus(413);
      assertThat(tooLarge).bodyJson().extractingPath("$.error.code").isEqualTo("REQUEST_TOO_LARGE");
      assertThat(storedFiles()).isEmpty();
    }
  }

  @Nested
  class WhoMayUpload {

    @Test
    void aGuestIsAskedToSignInAndAnEmployeeIsRefusedBeforeTheBodyIsLookedAt() {
      MvcTestResult guest =
          mvc.post()
              .uri("/api/admin/products/" + wafers + "/image")
              .header("Origin", ORIGIN)
              .contentType(MediaType.APPLICATION_JSON)
              .content("{}")
              .exchange();
      assertThat(guest).hasStatus(401);

      UUID employee = identity.employee("dilnoza.kassa", "Dilnoza");
      identity.session(employee, OTHER_TOKEN, Duration.ofMinutes(1), Duration.ZERO);
      assertThat(send(mvc.post().uri("/api/admin/products/not-an-id/image"), OTHER_TOKEN, "{}"))
          .hasStatus(403);
      String upload =
          "{\"filename\":\"a.jpg\",\"contentBase64\":\"%s\",\"version\":4}"
              .formatted(Pictures.base64(Pictures.jpeg(60, 40)));
      assertThat(
              send(mvc.post().uri("/api/admin/products/" + wafers + "/image"), OTHER_TOKEN, upload))
          .hasStatus(403);
      assertThat(storedFiles()).isEmpty();
    }

    @Test
    void theSessionIsCheckedAgainBeforeThePictureIsWorkedOn() {
      identity.sync();
      AuthenticatedSession administrator =
          auth.authenticate(IdentityFixture.SESSION_TOKEN, Set.of(), false);
      auth.signOut(administrator);
      identity.sync();
      String picture = Pictures.base64(Pictures.jpeg(60, 40));

      assertFailsWith(
          ErrorCode.UNAUTHENTICATED,
          () -> management.replaceImage(administrator, wafers, "a.jpg", picture, 4));
      // not even a picture that could never be stored gets a different answer
      assertFailsWith(
          ErrorCode.UNAUTHENTICATED,
          () -> management.replaceImage(administrator, wafers, "a.gif", "not base64", 4));
      assertThat(storedFiles()).isEmpty();
    }
  }

  @Nested
  class ServingAPhoto {

    private static final String KEY = "0f0e0d0c-0b0a-4908-8706-050403020100.webp";

    @Test
    void answersNotFoundWithoutCachingForAPhotoThatIsNotThere() {
      MvcTestResult missing = mvc.get().uri("/api/media/" + KEY).exchange();

      assertError(missing, 404, "NOT_FOUND", "The image was not found");
      assertThat(missing.getResponse().getHeaders("Cache-Control")).containsExactly("no-store");
    }

    @Test
    void neverServesAnythingButAProductPhoto() throws IOException {
      // the payment QR lives in the same directory and is not for everyone
      String qr = KEY.replace(".webp", ".png");
      Files.write(MEDIA.resolve(qr), Pictures.png(20, 20, false));
      Files.writeString(MEDIA.resolve("notes.txt"), "private");

      for (String key : List.of(qr, "notes.txt", "..%2F" + KEY, KEY.toUpperCase(Locale.ROOT))) {
        assertThat(mvc.get().uri("/api/media/" + key)).as(key).hasStatus(404);
      }
      assertError(
          mvc.get().uri("/api/media/" + "x".repeat(81)).exchange(),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertError(
          mvc.get().uri("/api/media/" + KEY + "?size=small").exchange(),
          400,
          "INVALID_REQUEST",
          INVALID);
    }

    @Test
    void doesNotServeAFileThatIsNotAWebpPictureUnderAPhotosKey() throws IOException {
      Files.writeString(MEDIA.resolve(KEY), "<html><script>alert(1)</script></html>");

      MvcTestResult result = mvc.get().uri("/api/media/" + KEY).exchange();

      assertError(result, 503, "MEDIA_UNAVAILABLE", "Image storage is temporarily unavailable");
      assertThat(result.getResponse().getHeaders("Cache-Control")).containsExactly("no-store");
    }
  }

  private MvcTestResult upload(UUID product, String filename, byte[] file, int version) {
    return send(
        product,
        JSON.writeValueAsString(
            mapOf(
                "filename", filename, "contentBase64", Pictures.base64(file), "version", version)));
  }

  private static String uploadOf(String contentBase64) {
    return "{\"filename\":\"a.jpg\",\"contentBase64\":\"%s\",\"version\":4}"
        .formatted(contentBase64);
  }

  private MvcTestResult send(UUID product, String body) {
    return send(
        mvc.post().uri("/api/admin/products/" + product + "/image"),
        IdentityFixture.SESSION_TOKEN,
        body);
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

  private static List<String> storedFiles() {
    try (Stream<Path> files = Files.list(MEDIA)) {
      return files.map(file -> file.getFileName().toString()).toList();
    } catch (IOException unreadable) {
      throw new UncheckedIOException(unreadable);
    }
  }

  private long count(String table) {
    return jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single();
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> readJson(String json) {
    return JSON.readValue(json, Map.class);
  }

  private static Map<String, Object> mapOf(Object... keysAndValues) {
    Map<String, Object> map = new LinkedHashMap<>();
    for (int i = 0; i < keysAndValues.length; i += 2) {
      map.put((String) keysAndValues[i], keysAndValues[i + 1]);
    }
    return map;
  }

  private static Path temporaryDirectory() {
    try {
      Path directory = Files.createTempDirectory("obo-photo-test");
      directory.toFile().deleteOnExit();
      return directory;
    } catch (IOException failure) {
      throw new IllegalStateException(failure);
    }
  }
}
