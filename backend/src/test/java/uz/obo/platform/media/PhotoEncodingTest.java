package uz.obo.platform.media;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.Failures.assertFailsWith;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.CRC32;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.media.application.MediaSettings;
import uz.obo.platform.media.application.PhotoEncoder;
import uz.obo.platform.testing.Pictures;

/** Uploaded pictures are decoded, turned upright, fitted and stored as WebP. */
class PhotoEncodingTest {

  private final PhotoEncoder encoder = encoder();

  @Test
  void storesAJpegAPngAndAWebpAsWebpOfTheSameSize() {
    for (byte[] upload :
        new byte[][] {
          Pictures.jpeg(300, 200), Pictures.png(300, 200, false), Pictures.webp(300, 200)
        }) {
      byte[] stored = encoder.toWebp(upload);

      assertThat(new String(stored, 0, 4, StandardCharsets.US_ASCII)).isEqualTo("RIFF");
      assertThat(new String(stored, 8, 4, StandardCharsets.US_ASCII)).isEqualTo("WEBP");
      BufferedImage picture = Pictures.read(stored);
      assertThat(picture.getWidth()).isEqualTo(300);
      assertThat(picture.getHeight()).isEqualTo(200);
      assertThat(Pictures.corners(picture)).isEqualTo("red green white blue");
    }
  }

  @Test
  void keepsTransparency() {
    BufferedImage transparent = Pictures.quarters(40, 40, true);
    for (int x = 0; x < 20; x++) {
      for (int y = 0; y < 20; y++) {
        transparent.setRGB(x, y, 0);
      }
    }
    ByteArrayOutputStream png = new ByteArrayOutputStream();
    assertThat(write(transparent, png)).isTrue();

    BufferedImage stored = Pictures.read(encoder.toWebp(png.toByteArray()));

    assertThat(stored.getColorModel().hasAlpha()).isTrue();
    assertThat(stored.getRGB(5, 5) >>> 24).isLessThan(16);
    assertThat(stored.getRGB(35, 35) >>> 24).isGreaterThan(240);
    // and a picture without transparency is stored without it
    assertThat(
            Pictures.read(encoder.toWebp(Pictures.png(40, 40, false))).getColorModel().hasAlpha())
        .isFalse();
  }

  @ParameterizedTest
  @CsvSource({
    "4000, 3000, 2000, 1500",
    "3000, 4000, 1500, 2000",
    "2001, 2001, 2000, 2000",
    "2000, 2000, 2000, 2000",
    "5000, 100, 2000, 40",
    "2400, 1, 2000, 1",
    "640, 480, 640, 480"
  })
  void fitsALargePictureInsideTwoThousandPixelsAndNeverEnlargesASmallOne(
      int width, int height, int storedWidth, int storedHeight) {
    BufferedImage stored = Pictures.read(encoder.toWebp(Pictures.jpeg(width, height)));

    assertThat(stored.getWidth()).isEqualTo(storedWidth);
    assertThat(stored.getHeight()).isEqualTo(storedHeight);
    if (height > 8) {
      assertThat(Pictures.corners(stored)).isEqualTo("red green white blue");
    }
  }

  @Test
  void decodesAVeryLargePhotoAtReducedSizeAndStillFitsIt() {
    // 6100 x 4000 is over the 24 megapixels up to which a picture is decoded whole
    BufferedImage stored = Pictures.read(encoder.toWebp(Pictures.jpeg(6100, 4000)));

    assertThat(stored.getWidth()).isEqualTo(2000);
    assertThat(stored.getHeight()).isEqualTo(1311);
    assertThat(Pictures.corners(stored)).isEqualTo("red green white blue");
  }

  @ParameterizedTest
  @CsvSource({
    "1, 60, 40, red green white blue",
    "2, 60, 40, green red blue white",
    "3, 60, 40, white blue red green",
    "4, 60, 40, blue white green red",
    "5, 40, 60, red blue white green",
    "6, 40, 60, blue red green white",
    "7, 40, 60, white green red blue",
    "8, 40, 60, green white blue red"
  })
  void turnsAPhotoTheWayItsCameraWasHeld(
      int orientation, int storedWidth, int storedHeight, String corners) {
    BufferedImage stored = Pictures.read(encoder.toWebp(Pictures.jpegHeld(orientation, 60, 40)));

    assertThat(stored.getWidth()).isEqualTo(storedWidth);
    assertThat(stored.getHeight()).isEqualTo(storedHeight);
    assertThat(Pictures.corners(stored)).isEqualTo(corners);
  }

  @Test
  void aNoteAboutOrientationItCannotReadLeavesThePhotoAsItIs() {
    byte[] held = Pictures.jpegHeld(6, 60, 40);
    for (int value : new int[] {0, 9, 600}) {
      byte[] odd = held.clone();
      odd[30] = (byte) (value >> 8);
      odd[31] = (byte) value;
      assertThat(Pictures.read(encoder.toWebp(odd)).getWidth()).as("value %d", value).isEqualTo(60);
    }
    byte[] cut = held.clone();
    cut[12] = 'X'; // no longer a TIFF block
    assertThat(Pictures.read(encoder.toWebp(cut)).getWidth()).isEqualTo(60);
  }

  @Test
  void goesByTheBytesNotByWhatTheFileIsCalled() {
    assertFailsWith(
        ErrorCode.INVALID_IMAGE,
        () ->
            encoder.toWebp(
                "<svg xmlns='http://www.w3.org/2000/svg'/>".getBytes(StandardCharsets.UTF_8)));
    assertFailsWith(
        ErrorCode.INVALID_IMAGE,
        () -> encoder.toWebp(new byte[] {'G', 'I', 'F', '8', '9', 'a', 1, 0, 1, 0}));
    assertFailsWith(ErrorCode.INVALID_IMAGE, () -> encoder.toWebp(new byte[0]));
    assertFailsWith(
        ErrorCode.INVALID_IMAGE,
        () -> encoder.toWebp(new byte[] {(byte) 0xff, (byte) 0xd8, (byte) 0xff}));
  }

  @Test
  void refusesAPictureThatIsCutShortOrDamaged() {
    for (byte[] whole :
        new byte[][] {
          Pictures.jpeg(300, 200), Pictures.png(300, 200, false), Pictures.webp(300, 200)
        }) {
      byte[] cut = Arrays.copyOf(whole, whole.length / 2);
      assertFailsWith(ErrorCode.INVALID_IMAGE, () -> encoder.toWebp(cut));
    }
    byte[] damaged = Pictures.png(300, 200, false);
    damaged[damaged.length / 2] ^= 0x55;
    assertFailsWith(ErrorCode.INVALID_IMAGE, () -> encoder.toWebp(damaged));
  }

  @Test
  void takesAPictureOfFortyMegapixelsAndNotOneRowMore() {
    // One bit a pixel, so that the test itself needs megabytes, not hundreds of them.
    BufferedImage stored = Pictures.read(encoder.toWebp(blank(8000, 5000)));
    assertThat(stored.getWidth()).isEqualTo(2000);
    assertThat(stored.getHeight()).isEqualTo(1250);

    assertFailsWith(ErrorCode.INVALID_IMAGE, () -> encoder.toWebp(blank(8000, 5001)));
  }

  @Test
  void refusesAPictureThatOnlyClaimsASize() {
    assertFailsWith(ErrorCode.INVALID_IMAGE, () -> encoder.toWebp(pngHeader(65535, 65535)));
    assertFailsWith(ErrorCode.INVALID_IMAGE, () -> encoder.toWebp(pngHeader(300, 200)));
    assertFailsWith(ErrorCode.INVALID_IMAGE, () -> encoder.toWebp(pngHeader(0, 10)));
  }

  @Test
  void refusesAnAnimation() {
    byte[] still = Pictures.webp(64, 48);
    assertThat(Pictures.read(encoder.toWebp(still)).getWidth()).isEqualTo(64);

    assertFailsWith(ErrorCode.INVALID_IMAGE, () -> encoder.toWebp(animationOf(still, 64, 48)));
  }

  @Test
  void storesLossyWebpAtQualityEightyFive() throws IOException {
    // Fine detail, so that the quality setting shows in the bytes.
    BufferedImage detailed = new BufferedImage(160, 120, BufferedImage.TYPE_INT_RGB);
    for (int x = 0; x < 160; x++) {
      for (int y = 0; y < 120; y++) {
        detailed.setRGB(x, y, (x * 37 ^ y * 91) * 0x010307 & 0xffffff);
      }
    }
    ByteArrayOutputStream png = new ByteArrayOutputStream();
    assertThat(write(detailed, png)).isTrue();

    byte[] stored = encoder.toWebp(png.toByteArray());

    assertThat(new String(stored, 12, 4, StandardCharsets.US_ASCII)).isEqualTo("VP8 ");
    assertThat(stored).isEqualTo(webpAt(detailed, 0.85f));
    assertThat(stored).isNotEqualTo(webpAt(detailed, 0.80f));
    assertThat(stored).isNotEqualTo(webpAt(detailed, 0.90f));
  }

  @Test
  void keepsNothingOfTheOriginalFile() {
    byte[] upload = Pictures.jpegHeld(6, 60, 40);
    byte[] withATail = Arrays.copyOf(upload, upload.length + 40);
    System.arraycopy(
        "<?php secret ?>".getBytes(StandardCharsets.US_ASCII), 0, withATail, upload.length, 15);

    String stored = new String(encoder.toWebp(withATail), StandardCharsets.ISO_8859_1);

    assertThat(stored).doesNotContain("Exif").doesNotContain("secret");
  }

  /** The encoder the application uses, taken from the module the way Spring wires it. */
  private static PhotoEncoder encoder() {
    try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
      context.registerBean(MediaSettings.class, () -> new MediaSettings(null));
      context.scan("uz.obo.platform.media.infrastructure");
      context.refresh();
      return context.getBean(PhotoEncoder.class);
    }
  }

  /** A whole, valid PNG of one colour. */
  private static byte[] blank(int width, int height) {
    ByteArrayOutputStream png = new ByteArrayOutputStream();
    assertThat(write(new BufferedImage(width, height, BufferedImage.TYPE_BYTE_BINARY), png))
        .isTrue();
    return png.toByteArray();
  }

  private static byte[] webpAt(BufferedImage picture, float quality) throws IOException {
    ImageWriter writer = ImageIO.getImageWritersByMIMEType("image/webp").next();
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ImageOutputStream output = new MemoryCacheImageOutputStream(bytes)) {
      ImageWriteParam how = writer.getDefaultWriteParam();
      how.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
      how.setCompressionType("Lossy");
      how.setCompressionQuality(quality);
      writer.setOutput(output);
      writer.write(null, new IIOImage(picture, null, null), how);
    } finally {
      writer.dispose();
    }
    return bytes.toByteArray();
  }

  /**
   * A real animated WebP of one frame, built around the picture data of a still one: the extended
   * header with its animation flag, the animation's settings, and the frame.
   */
  private static byte[] animationOf(byte[] still, int width, int height) {
    byte[] frame = Arrays.copyOfRange(still, 12, still.length); // the "VP8 " chunk, whole
    ByteBuffer file = ByteBuffer.allocate(12 + 18 + 14 + 24 + frame.length);
    file.order(ByteOrder.LITTLE_ENDIAN);
    file.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(file.capacity() - 8);
    file.put("WEBPVP8X".getBytes(StandardCharsets.US_ASCII)).putInt(10);
    file.put((byte) 0x02).put(new byte[3]);
    put24(file, width - 1);
    put24(file, height - 1);
    file.put("ANIM".getBytes(StandardCharsets.US_ASCII)).putInt(6).putInt(0).putShort((short) 0);
    file.put("ANMF".getBytes(StandardCharsets.US_ASCII)).putInt(16 + frame.length);
    put24(file, 0);
    put24(file, 0);
    put24(file, width - 1);
    put24(file, height - 1);
    put24(file, 100);
    file.put((byte) 0).put(frame);
    return file.array();
  }

  private static void put24(ByteBuffer file, int value) {
    file.put((byte) value).put((byte) (value >> 8)).put((byte) (value >> 16));
  }

  /** A PNG signature and header that claim a size; there is no picture data behind them. */
  private static byte[] pngHeader(int width, int height) {
    ByteBuffer file = ByteBuffer.allocate(8 + 25);
    file.put(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'});
    byte[] header =
        ByteBuffer.allocate(17)
            .put("IHDR".getBytes(StandardCharsets.US_ASCII))
            .putInt(width)
            .putInt(height)
            .put(new byte[] {8, 2, 0, 0, 0})
            .array();
    CRC32 crc = new CRC32();
    crc.update(header);
    file.putInt(13).put(header).putInt((int) crc.getValue());
    return file.array();
  }

  private static boolean write(BufferedImage picture, ByteArrayOutputStream out) {
    try {
      return ImageIO.write(picture, "png", out);
    } catch (IOException unwritable) {
      throw new UncheckedIOException(unwritable);
    }
  }
}
