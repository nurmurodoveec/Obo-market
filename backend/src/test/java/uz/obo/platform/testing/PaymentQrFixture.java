package uz.obo.platform.testing;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * A payment QR for tests: a real one-pixel PNG in a temporary image directory. Point the
 * application at {@link #MEDIA} and approve {@link #SHA256} to have it treat the image as the
 * shop's payment QR once {@link #activate} has recorded it.
 */
public final class PaymentQrFixture {

  public static final byte[] IMAGE =
      Base64.getDecoder()
          .decode(
              "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJ"
                  + "RU5ErkJggg==");

  public static final String SHA256 = sha256(IMAGE);
  public static final Path MEDIA = temporaryDirectory();

  private PaymentQrFixture() {}

  /** Stores the image file, records it and makes it the shop's active payment QR. */
  public static UUID activate(JdbcClient jdbc, UUID admin) {
    String key = UUID.randomUUID() + ".png";
    try {
      Files.write(MEDIA.resolve(key), IMAGE);
    } catch (IOException failure) {
      throw new IllegalStateException(failure);
    }
    return record(jdbc, admin, key, SHA256, IMAGE.length, true);
  }

  /** Records an image with this hash as the shop's payment QR, without storing any file. */
  public static UUID record(
      JdbcClient jdbc, UUID admin, String key, String sha256, int sizeBytes, boolean enabled) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            INSERT INTO payment_qr_assets (id, storage_key, sha256, size_bytes, width, height,
              created_by_id)
            VALUES (?, ?, ?, ?, 600, 600, ?)
            """)
        .params(id, key, sha256, sizeBytes, admin)
        .update();
    jdbc.sql(
            """
            UPDATE payment_qr_configuration
            SET asset_id = ?, enabled = ?, verified_at = now(), verified_by_id = ?,
              version = version + 1
            """)
        .params(id, enabled, admin)
        .update();
    return id;
  }

  private static String sha256(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  private static Path temporaryDirectory() {
    try {
      Path directory = Files.createTempDirectory("obo-media-test");
      directory.toFile().deleteOnExit();
      return directory;
    } catch (IOException failure) {
      throw new IllegalStateException(failure);
    }
  }
}
