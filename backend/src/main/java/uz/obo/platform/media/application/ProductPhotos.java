package uz.obo.platform.media.application;

import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;

/**
 * The photos of products: taking an upload in, keeping it, handing it out.
 *
 * <p>A photo is stored under a random key and never changed afterwards, so whoever has its address
 * may keep the picture for good. What is stored is always a WebP this application encoded itself.
 */
@Service
public class ProductPhotos {

  /** The largest file that may be uploaded, in bytes. */
  public static final int MAX_UPLOAD_BYTES = 5 * 1024 * 1024;

  /** How many uploads are decoded and encoded at once; the next one is told to come back. */
  private static final int WORKING_AT_ONCE = 2;

  private static final String ADDRESS = "/api/media/";
  private static final String MIME_TYPE = "image/webp";
  private static final Pattern KEY =
      Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}\\.webp");
  private static final Pattern PICTURE_NAME =
      Pattern.compile(".*\\.(?:jpe?g|png|webp)", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
  private static final Pattern UNSAFE_IN_A_NAME = Pattern.compile("[\\\\/:\\u0000-\\u001f\\u007f]");
  private static final Pattern BASE64 = Pattern.compile("[A-Za-z0-9+/]*={0,2}");
  private static final int MAX_NAME_LENGTH = 160;
  private static final int MAX_BASE64_LENGTH = (MAX_UPLOAD_BYTES + 2) / 3 * 4;

  private final WritableImageStore store;
  private final PhotoEncoder encoder;
  private final Semaphore working = new Semaphore(WORKING_AT_ONCE);

  ProductPhotos(WritableImageStore store, PhotoEncoder encoder) {
    this.store = store;
    this.encoder = encoder;
  }

  /**
   * A photo that has been stored.
   *
   * @param url the address the shop serves it at
   */
  public record StoredPhoto(String key, String url, String mimeType, int sizeBytes) {}

  /**
   * Checks an uploaded picture, re-encodes it and stores it under a new key. The caller attaches
   * the result to a product, or {@link #discard}s it.
   *
   * @param filename the name the file had on the uploader's device; only its extension matters
   * @param contentBase64 the file, in canonical base64
   * @throws ApplicationException {@code MEDIA_UNAVAILABLE} when there is no image storage or it
   *     cannot be written; {@code MEDIA_BUSY} when too many uploads are being worked on; {@code
   *     INVALID_IMAGE} when it is not a JPEG, PNG or WebP picture within the limits; {@code
   *     INVALID_UPLOAD} when the name or the encoding is not acceptable
   */
  public StoredPhoto store(String filename, String contentBase64) {
    if (!store.isConfigured()) {
      throw new ApplicationException(
          ErrorCode.MEDIA_UNAVAILABLE, "Image storage is not configured");
    }
    if (!working.tryAcquire()) {
      throw new ApplicationException(ErrorCode.MEDIA_BUSY);
    }
    try {
      if (!PICTURE_NAME.matcher(filename).matches()) {
        throw new ApplicationException(
            ErrorCode.INVALID_IMAGE, "Only JPEG, PNG and WebP images are supported");
      }
      byte[] photo = encoder.toWebp(decode(filename, contentBase64));
      if (photo.length == 0 || photo.length > ImageStore.MAX_BYTES) {
        throw new ApplicationException(ErrorCode.INVALID_IMAGE);
      }
      String key = UUID.randomUUID() + ".webp";
      try {
        store.write(key, photo);
      } catch (ApplicationException unwritable) {
        throw new ApplicationException(
            ErrorCode.MEDIA_UNAVAILABLE, "Image storage is temporarily unavailable");
      }
      return new StoredPhoto(key, ADDRESS + key, MIME_TYPE, photo.length);
    } finally {
      working.release();
    }
  }

  /**
   * Removes a photo that was stored but never attached to anything. Best effort: a photo that
   * cannot be removed now stays as an unused file and harms nothing.
   */
  public void discard(StoredPhoto photo) {
    try {
      store.delete(photo.key());
    } catch (ApplicationException leftBehind) {
      // Nothing refers to it; the store has already logged why it is still there.
    }
  }

  /**
   * The bytes of a stored product photo.
   *
   * @throws ApplicationException {@code NOT_FOUND} when there is no such photo, also for a key of
   *     any other kind of image; {@code MEDIA_UNAVAILABLE} when storage cannot be read, or what it
   *     holds under that key is not a WebP picture
   */
  public byte[] read(String key) {
    if (key == null || !KEY.matcher(key).matches()) {
      throw missing();
    }
    if (!store.isConfigured()) {
      throw new ApplicationException(
          ErrorCode.MEDIA_UNAVAILABLE, "Image storage is not configured");
    }
    byte[] photo;
    try {
      photo = store.read(key).orElseThrow(ProductPhotos::missing);
    } catch (ApplicationException failure) {
      if (failure.code() == ErrorCode.NOT_FOUND) {
        throw failure;
      }
      throw unreadable();
    }
    if (!isWebp(photo)) {
      throw unreadable();
    }
    return photo;
  }

  /** The file as it was on the uploader's device. */
  private static byte[] decode(String filename, String contentBase64) {
    if (filename.isEmpty()
        || filename.length() > MAX_NAME_LENGTH
        || UNSAFE_IN_A_NAME.matcher(filename).find()
        || contentBase64.length() > MAX_BASE64_LENGTH
        || contentBase64.length() % 4 != 0
        || !BASE64.matcher(contentBase64).matches()) {
      throw new ApplicationException(ErrorCode.INVALID_UPLOAD);
    }
    byte[] file;
    try {
      file = Base64.getDecoder().decode(contentBase64);
    } catch (IllegalArgumentException malformed) {
      throw new ApplicationException(ErrorCode.INVALID_UPLOAD);
    }
    // One file has one encoding: a text that decodes to it but is spelled differently is refused.
    if (file.length == 0
        || file.length > MAX_UPLOAD_BYTES
        || !Base64.getEncoder().encodeToString(file).equals(contentBase64)) {
      throw new ApplicationException(ErrorCode.INVALID_UPLOAD);
    }
    return file;
  }

  private static boolean isWebp(byte[] bytes) {
    return bytes.length >= 12
        && Arrays.equals(bytes, 0, 4, new byte[] {'R', 'I', 'F', 'F'}, 0, 4)
        && Arrays.equals(bytes, 8, 12, new byte[] {'W', 'E', 'B', 'P'}, 0, 4);
  }

  private static ApplicationException missing() {
    return new ApplicationException(ErrorCode.NOT_FOUND, "The image was not found");
  }

  private static ApplicationException unreadable() {
    return new ApplicationException(
        ErrorCode.MEDIA_UNAVAILABLE, "Image storage is temporarily unavailable");
  }
}
