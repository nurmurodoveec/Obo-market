package uz.obo.platform.media.application;

import java.util.Optional;

/**
 * The images the shop has stored: product photos and the payment QR. An image is named by a key its
 * uploader was given, a random id and an extension, never by anything a visitor chooses.
 */
public interface ImageStore {

  /** The largest image that is ever stored or read, in bytes. */
  int MAX_BYTES = 5 * 1024 * 1024;

  /**
   * The bytes of an image, or empty when there is no image with that key.
   *
   * @throws uz.obo.platform.common.error.ApplicationException {@code MEDIA_UNAVAILABLE} when image
   *     storage is not configured or cannot be read right now
   * @throws IllegalArgumentException when {@code key} is not a key this store hands out
   */
  Optional<byte[]> read(String key);
}
