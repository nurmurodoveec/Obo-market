package uz.obo.platform.media.application;

/**
 * Image storage for the part of the application that puts images into it. Whoever only shows images
 * asks for an {@link ImageStore}.
 */
public interface WritableImageStore extends ImageStore {

  /** Whether this installation has image storage at all. */
  boolean isConfigured();

  /**
   * Stores a new image. A key is used once: an image is never written over.
   *
   * @throws uz.obo.platform.common.error.ApplicationException {@code MEDIA_UNAVAILABLE} when image
   *     storage is not configured or cannot be written right now
   * @throws IllegalArgumentException when {@code key} is not a key this store hands out, or the
   *     image is empty or larger than {@link #MAX_BYTES}
   */
  void write(String key, byte[] image);

  /**
   * Removes an image that nothing refers to. Removing one that is not there is not an error.
   *
   * @throws uz.obo.platform.common.error.ApplicationException {@code MEDIA_UNAVAILABLE}
   * @throws IllegalArgumentException when {@code key} is not a key this store hands out
   */
  void delete(String key);
}
