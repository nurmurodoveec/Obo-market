package uz.obo.platform.media.infrastructure;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Optional;

/**
 * The kinds of picture file a product photo may be uploaded as, told apart by their first bytes.
 */
enum PictureFormat {
  JPEG("jpeg"),
  PNG("png"),
  WEBP("webp");

  private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};
  private static final int WEBP_ANIMATION_FLAG = 0x02;

  private final String imageIoName;

  PictureFormat(String imageIoName) {
    this.imageIoName = imageIoName;
  }

  String imageIoName() {
    return imageIoName;
  }

  /** The format of a still picture; empty for anything else, an animated WebP included. */
  static Optional<PictureFormat> of(byte[] file) {
    if (file.length >= 3
        && (file[0] & 0xff) == 0xff
        && (file[1] & 0xff) == 0xd8
        && (file[2] & 0xff) == 0xff) {
      return Optional.of(JPEG);
    }
    if (file.length >= PNG_SIGNATURE.length
        && Arrays.equals(file, 0, PNG_SIGNATURE.length, PNG_SIGNATURE, 0, PNG_SIGNATURE.length)) {
      return Optional.of(PNG);
    }
    if (file.length >= 16 && ascii(file, 0).equals("RIFF") && ascii(file, 8).equals("WEBP")) {
      boolean animated =
          ascii(file, 12).equals("VP8X")
              && file.length > 20
              && (file[20] & WEBP_ANIMATION_FLAG) != 0;
      return animated ? Optional.empty() : Optional.of(WEBP);
    }
    return Optional.empty();
  }

  private static String ascii(byte[] file, int offset) {
    return new String(file, offset, 4, StandardCharsets.US_ASCII);
  }
}
