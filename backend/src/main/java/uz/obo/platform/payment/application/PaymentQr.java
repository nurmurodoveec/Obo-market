package uz.obo.platform.payment.application;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.media.application.ImageStore;
import uz.obo.platform.payment.domain.QrAsset;
import uz.obo.platform.payment.domain.QrAssets;

/**
 * The shop's static payment QR: one image customers scan to pay, after which an administrator
 * records the payment by hand. It is offered only while it is switched on and the stored image is
 * the very one the owner approved, so a swapped image can never be shown to customers.
 */
@Service
public class PaymentQr {

  private static final Logger log = LoggerFactory.getLogger(PaymentQr.class);
  private static final byte[] PNG_SIGNATURE = {(byte) 137, 80, 78, 71, 13, 10, 26, 10};

  private final QrAssets assets;
  private final PaymentSettings settings;
  private final ImageStore images;

  public PaymentQr(QrAssets assets, PaymentSettings settings, ImageStore images) {
    this.assets = assets;
    this.settings = settings;
    this.images = images;
  }

  /**
   * The image customers pay with, as other modules see it.
   *
   * @param sha256 lower-case hex SHA-256 of the image file
   */
  public record ActiveQr(
      UUID id,
      String storageKey,
      String sha256,
      int sizeBytes,
      int width,
      int height,
      Instant createdAt) {

    static ActiveQr of(QrAsset asset) {
      return new ActiveQr(
          asset.id(),
          asset.storageKey(),
          asset.sha256(),
          asset.sizeBytes(),
          asset.width(),
          asset.height(),
          asset.createdAt());
    }
  }

  /** Why the payment QR cannot be shown, or that it can. */
  public enum State {
    /** No image has been uploaded. */
    NOT_CONFIGURED,
    /** The stored image is not the one the owner approved. */
    UNVERIFIED,
    /** The administrator has switched the payment QR off. */
    DISABLED,
    ACTIVE
  }

  /**
   * @param qr the image to pay with; present exactly when {@code state} is {@link State#ACTIVE}
   */
  public record Status(State state, Optional<ActiveQr> qr) {}

  /**
   * Whether the payment QR can be shown right now and, if not, why. Must be called inside a
   * transaction; the setting cannot change until that transaction ends.
   *
   * @throws ApplicationException {@code PAYMENT_QR_UNAVAILABLE} (404) when the database has no row
   *     for the setting. The running system answers the same, so an order is never made without the
   *     payment step merely because that row is missing.
   */
  public Status status() {
    QrAssets.Setting setting =
        assets.lock().orElseThrow(() -> new ApplicationException(ErrorCode.PAYMENT_QR_NOT_FOUND));
    if (setting.asset().isEmpty()) {
      return new Status(State.NOT_CONFIGURED, Optional.empty());
    }
    QrAsset asset = setting.asset().get();
    if (!settings.approvedQrHash().filter(asset.sha256()::equals).isPresent()) {
      return new Status(State.UNVERIFIED, Optional.empty());
    }
    if (!setting.enabled()) {
      return new Status(State.DISABLED, Optional.empty());
    }
    return new Status(State.ACTIVE, Optional.of(ActiveQr.of(asset)));
  }

  /**
   * The image to pay with, if the payment step is on. Must be called inside a transaction; the
   * setting cannot change until that transaction ends. With no approved image configured the
   * payment step is off and the setting is not read at all.
   *
   * @throws ApplicationException as {@link #status()}
   */
  public Optional<ActiveQr> active() {
    return settings.approvedQrHash().isEmpty() ? Optional.empty() : status().qr();
  }

  /**
   * Whether customers currently pay by the payment QR before their order is created. Not a
   * read-only transaction: reading the setting takes a row lock, which PostgreSQL refuses there.
   */
  @Transactional
  public boolean isOn() {
    return active().isPresent();
  }

  /**
   * The image file, checked byte for byte against what was recorded when it was uploaded.
   *
   * @throws ApplicationException {@code MEDIA_UNAVAILABLE} when storage cannot be read, {@code
   *     PAYMENT_QR_INTEGRITY} when the file is missing or is not the recorded image
   */
  public byte[] image(ActiveQr qr) {
    byte[] bytes =
        images
            .read(qr.storageKey())
            .filter(file -> file.length == qr.sizeBytes())
            .filter(file -> startsWithPngSignature(file) && sha256(file).equals(qr.sha256()))
            .orElse(null);
    if (bytes == null) {
      log.error("Payment QR image {} is missing or does not match its record", qr.id());
      throw new ApplicationException(ErrorCode.PAYMENT_QR_INTEGRITY);
    }
    return bytes;
  }

  private static boolean startsWithPngSignature(byte[] file) {
    return file.length >= PNG_SIGNATURE.length
        && Arrays.equals(file, 0, PNG_SIGNATURE.length, PNG_SIGNATURE, 0, PNG_SIGNATURE.length);
  }

  private static String sha256(byte[] file) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }
}
