package uz.obo.platform.media.application;

/** Turns a photo somebody uploaded into the one form the shop stores and serves. */
public interface PhotoEncoder {

  /** The longest side of a stored photo, in pixels; a larger one is scaled down to it. */
  int MAX_SIDE = 2000;

  /** The most pixels an uploaded photo may have. */
  long MAX_SOURCE_PIXELS = 40_000_000L;

  /**
   * Decodes a JPEG, PNG or WebP picture, turns it the way its camera held it, scales it down to fit
   * {@link #MAX_SIDE}, and encodes it as WebP. Nothing of the original file is kept: no metadata,
   * no trailing bytes.
   *
   * @throws uz.obo.platform.common.error.ApplicationException {@code INVALID_IMAGE} when the bytes
   *     are not one whole still picture of those formats, or it is beyond the limits
   */
  byte[] toWebp(byte[] original);
}
