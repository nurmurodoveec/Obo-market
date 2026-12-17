package uz.obo.platform.media.infrastructure;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * How a camera held the picture, as its JPEG file records it (EXIF orientation, 1 to 8). A phone
 * stores every photo the way its sensor lies and notes which way is up; a viewer turns it. The
 * stored photo carries no such note, so it is turned once, here.
 */
enum Orientation {
  UPRIGHT,
  MIRRORED,
  UPSIDE_DOWN,
  MIRRORED_UPSIDE_DOWN,
  TRANSPOSED,
  ON_ITS_LEFT_SIDE,
  TRANSVERSED,
  ON_ITS_RIGHT_SIDE;

  private static final int APP1 = 0xe1;
  private static final int START_OF_SCAN = 0xda;
  private static final int ORIENTATION_TAG = 0x0112;
  private static final int SHORT = 3;
  private static final byte[] EXIF_HEADER = {'E', 'x', 'i', 'f', 0, 0};

  /** The orientation a file records; upright when it records none or is not a JPEG. */
  static Orientation of(byte[] file, PictureFormat format) {
    if (format != PictureFormat.JPEG) {
      return UPRIGHT;
    }
    try {
      int recorded = recordedIn(file);
      return recorded >= 1 && recorded <= 8 ? values()[recorded - 1] : UPRIGHT;
    } catch (RuntimeException unreadable) {
      // A damaged note about orientation is no reason to refuse a picture that decoded cleanly.
      return UPRIGHT;
    }
  }

  /** Walks the JPEG's segments up to the picture data, looking for the EXIF block. */
  private static int recordedIn(byte[] file) {
    ByteBuffer jpeg = ByteBuffer.wrap(file).order(ByteOrder.BIG_ENDIAN);
    int position = 2;
    while (position + 4 <= file.length && (file[position] & 0xff) == 0xff) {
      int marker = file[position + 1] & 0xff;
      int length = jpeg.getShort(position + 2) & 0xffff;
      if (marker == START_OF_SCAN || length < 2) {
        break;
      }
      int body = position + 4;
      if (marker == APP1 && startsWithExifHeader(file, body)) {
        return orientationIn(
            ByteBuffer.wrap(file, body + EXIF_HEADER.length, length - 2 - EXIF_HEADER.length)
                .slice());
      }
      position += 2 + length;
    }
    return 0;
  }

  private static boolean startsWithExifHeader(byte[] file, int at) {
    if (at + EXIF_HEADER.length > file.length) {
      return false;
    }
    for (int i = 0; i < EXIF_HEADER.length; i++) {
      if (file[at + i] != EXIF_HEADER[i]) {
        return false;
      }
    }
    return true;
  }

  /** Reads the orientation entry of the first directory of a TIFF block. */
  private static int orientationIn(ByteBuffer tiff) {
    char order = (char) tiff.get(0);
    tiff.order(order == 'I' ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
    if ((order != 'I' && order != 'M') || tiff.get(1) != tiff.get(0) || tiff.getShort(2) != 42) {
      return 0;
    }
    int directory = tiff.getInt(4);
    int entries = tiff.getShort(directory) & 0xffff;
    for (int i = 0; i < entries; i++) {
      int entry = directory + 2 + i * 12;
      if ((tiff.getShort(entry) & 0xffff) == ORIENTATION_TAG) {
        boolean oneShort = tiff.getShort(entry + 2) == SHORT && tiff.getInt(entry + 4) == 1;
        return oneShort ? tiff.getShort(entry + 8) & 0xffff : 0;
      }
    }
    return 0;
  }

  /** The picture as it should be looked at. */
  BufferedImage apply(BufferedImage picture) {
    if (this == UPRIGHT) {
      return picture;
    }
    int width = picture.getWidth();
    int height = picture.getHeight();
    boolean turned = ordinal() >= TRANSPOSED.ordinal();
    BufferedImage upright =
        new BufferedImage(turned ? height : width, turned ? width : height, picture.getType());
    for (int y = 0; y < height; y++) {
      for (int x = 0; x < width; x++) {
        int toX;
        int toY;
        switch (this) {
          case MIRRORED -> {
            toX = width - 1 - x;
            toY = y;
          }
          case UPSIDE_DOWN -> {
            toX = width - 1 - x;
            toY = height - 1 - y;
          }
          case MIRRORED_UPSIDE_DOWN -> {
            toX = x;
            toY = height - 1 - y;
          }
          case TRANSPOSED -> {
            toX = y;
            toY = x;
          }
          case ON_ITS_LEFT_SIDE -> {
            toX = height - 1 - y;
            toY = x;
          }
          case TRANSVERSED -> {
            toX = height - 1 - y;
            toY = width - 1 - x;
          }
          default -> {
            toX = y;
            toY = width - 1 - x;
          }
        }
        upright.setRGB(toX, toY, picture.getRGB(x, y));
      }
    }
    return upright;
  }
}
