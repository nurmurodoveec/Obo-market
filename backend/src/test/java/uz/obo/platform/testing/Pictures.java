package uz.obo.platform.testing;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.Base64;
import javax.imageio.ImageIO;

/** Picture files made on the spot, for tests of everything that takes an uploaded photo. */
public final class Pictures {

  private Pictures() {}

  /**
   * A picture whose four quarters are plainly different, so a test can tell which way up it is: red
   * top left, green top right, blue bottom left, white bottom right.
   */
  public static BufferedImage quarters(int width, int height, boolean transparent) {
    BufferedImage picture =
        new BufferedImage(
            width, height, transparent ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
    Graphics2D graphics = picture.createGraphics();
    Color[] colours = {Color.RED, Color.GREEN, Color.BLUE, Color.WHITE};
    for (int quarter = 0; quarter < 4; quarter++) {
      graphics.setColor(colours[quarter]);
      graphics.fillRect(
          quarter % 2 * (width / 2), quarter / 2 * (height / 2), width - width / 2, height);
    }
    graphics.dispose();
    return picture;
  }

  public static byte[] jpeg(int width, int height) {
    return file(quarters(width, height, false), "jpeg");
  }

  public static byte[] png(int width, int height, boolean transparent) {
    return file(quarters(width, height, transparent), "png");
  }

  public static byte[] webp(int width, int height) {
    return file(quarters(width, height, false), "webp");
  }

  /** A JPEG that says, the way a phone does, which way its camera was held (EXIF 1 to 8). */
  public static byte[] jpegHeld(int orientation, int width, int height) {
    byte[] plain = jpeg(width, height);
    ByteBuffer exif = ByteBuffer.allocate(36);
    exif.put(new byte[] {(byte) 0xff, (byte) 0xe1}).putShort((short) 34);
    exif.put(new byte[] {'E', 'x', 'i', 'f', 0, 0});
    exif.put(new byte[] {'M', 'M'}).putShort((short) 42).putInt(8);
    exif.putShort((short) 1); // one entry
    exif.putShort((short) 0x0112).putShort((short) 3).putInt(1);
    exif.putShort((short) orientation).putShort((short) 0);
    exif.putInt(0); // no further directory
    ByteArrayOutputStream file = new ByteArrayOutputStream();
    file.write(plain, 0, 2);
    file.writeBytes(exif.array());
    file.write(plain, 2, plain.length - 2);
    return file.toByteArray();
  }

  public static String base64(byte[] file) {
    return Base64.getEncoder().encodeToString(file);
  }

  public static BufferedImage read(byte[] file) {
    try {
      BufferedImage picture = ImageIO.read(new ByteArrayInputStream(file));
      if (picture == null) {
        throw new IllegalStateException("Not a picture ImageIO can read");
      }
      return picture;
    } catch (IOException unreadable) {
      throw new UncheckedIOException(unreadable);
    }
  }

  /** What the colour at a point is closest to: "red", "green", "blue", "white" or "other". */
  public static String colourAt(BufferedImage picture, int x, int y) {
    Color colour = new Color(picture.getRGB(x, y));
    boolean red = colour.getRed() > 160;
    boolean green = colour.getGreen() > 160;
    boolean blue = colour.getBlue() > 160;
    if (red && green && blue) {
      return "white";
    }
    if (red && !green && !blue) {
      return "red";
    }
    if (green && !red && !blue) {
      return "green";
    }
    if (blue && !red && !green) {
      return "blue";
    }
    return "other";
  }

  /** The colours of the four corners, clockwise from the top left. */
  public static String corners(BufferedImage picture) {
    int right = picture.getWidth() - 3;
    int bottom = picture.getHeight() - 3;
    return String.join(
        " ",
        colourAt(picture, 2, 2),
        colourAt(picture, right, 2),
        colourAt(picture, right, bottom),
        colourAt(picture, 2, bottom));
  }

  private static byte[] file(BufferedImage picture, String format) {
    try {
      ByteArrayOutputStream file = new ByteArrayOutputStream();
      if (!ImageIO.write(picture, format, file)) {
        throw new IllegalStateException("ImageIO cannot write " + format);
      }
      return file.toByteArray();
    } catch (IOException unwritable) {
      throw new UncheckedIOException(unwritable);
    }
  }
}
