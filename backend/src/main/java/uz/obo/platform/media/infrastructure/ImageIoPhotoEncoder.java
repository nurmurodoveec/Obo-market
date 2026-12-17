package uz.obo.platform.media.infrastructure;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import org.springframework.stereotype.Component;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.media.application.PhotoEncoder;

/**
 * Re-encodes photos with the JDK's ImageIO: its own JPEG and PNG readers, and the WebP reader and
 * writer the {@code webp-imageio} library adds.
 *
 * <p>What kind of picture the bytes are is decided from the bytes, never from a file name. A
 * decoder that warns about its input (a truncated file, for one) makes the picture invalid.
 */
@Component
class ImageIoPhotoEncoder implements PhotoEncoder {

  private static final float QUALITY = 0.85f;

  /**
   * A JPEG or PNG with more pixels than this is decoded at every second pixel, which bounds the
   * memory one upload can take. It is far larger than what is stored, so nothing visible is lost.
   */
  private static final long DECODE_WHOLE_UP_TO_PIXELS = 24_000_000L;

  @Override
  public byte[] toWebp(byte[] original) {
    try {
      PictureFormat format = PictureFormat.of(original).orElseThrow(IOException::new);
      BufferedImage picture = decode(original, format);
      picture = fitInside(picture, MAX_SIDE);
      picture = Orientation.of(original, format).apply(picture);
      return encode(picture);
    } catch (IOException | RuntimeException invalid) {
      // Decoders report bad input in many ways; to the uploader it is one thing.
      throw new ApplicationException(ErrorCode.INVALID_IMAGE);
    }
  }

  private static BufferedImage decode(byte[] original, PictureFormat format) throws IOException {
    Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(format.imageIoName());
    if (!readers.hasNext()) {
      throw new IOException("No reader for " + format);
    }
    ImageReader reader = readers.next();
    AtomicBoolean warned = new AtomicBoolean();
    reader.addIIOReadWarningListener((source, warning) -> warned.set(true));
    try (ImageInputStream input =
        new MemoryCacheImageInputStream(new ByteArrayInputStream(original))) {
      reader.setInput(input, true, true);
      long width = reader.getWidth(0);
      long height = reader.getHeight(0);
      if (width * height > MAX_SOURCE_PIXELS) {
        throw new IOException("Picture beyond the limits");
      }
      ImageReadParam how = reader.getDefaultReadParam();
      if (format != PictureFormat.WEBP && width * height > DECODE_WHOLE_UP_TO_PIXELS) {
        how.setSourceSubsampling(2, 2, 0, 0);
      }
      BufferedImage picture = reader.read(0, how);
      if (picture == null || warned.get()) {
        throw new IOException("Picture could not be decoded cleanly");
      }
      return picture;
    } finally {
      reader.dispose();
    }
  }

  /**
   * The picture no larger than {@code side} on either side, never enlarged, as plain sRGB with or
   * without transparency. Large reductions go by halves, which keeps fine detail from turning into
   * noise.
   */
  private static BufferedImage fitInside(BufferedImage picture, int side) {
    int width = picture.getWidth();
    int height = picture.getHeight();
    double scale = Math.min(1.0, Math.min((double) side / width, (double) side / height));
    int targetWidth = Math.max(1, (int) Math.round(width * scale));
    int targetHeight = Math.max(1, (int) Math.round(height * scale));
    int type =
        picture.getColorModel().hasAlpha()
            ? BufferedImage.TYPE_INT_ARGB
            : BufferedImage.TYPE_INT_RGB;
    BufferedImage current = picture;
    while (current.getWidth() >= targetWidth * 2 && current.getHeight() >= targetHeight * 2) {
      current =
          redraw(
              current,
              current.getWidth() / 2,
              current.getHeight() / 2,
              type,
              RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    }
    if (current.getWidth() != targetWidth
        || current.getHeight() != targetHeight
        || current.getType() != type) {
      current =
          redraw(
              current, targetWidth, targetHeight, type, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
    }
    return current;
  }

  private static BufferedImage redraw(
      BufferedImage source, int width, int height, int type, Object interpolation) {
    BufferedImage target = new BufferedImage(width, height, type);
    Graphics2D graphics = target.createGraphics();
    try {
      graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, interpolation);
      graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
      graphics.setRenderingHint(
          RenderingHints.KEY_COLOR_RENDERING, RenderingHints.VALUE_COLOR_RENDER_QUALITY);
      if (!graphics.drawImage(source, 0, 0, width, height, null)) {
        throw new IllegalStateException("The picture was not drawn completely");
      }
    } finally {
      graphics.dispose();
    }
    return target;
  }

  private static byte[] encode(BufferedImage picture) throws IOException {
    Iterator<ImageWriter> writers = ImageIO.getImageWritersByMIMEType("image/webp");
    if (!writers.hasNext()) {
      throw new IOException("No WebP writer");
    }
    ImageWriter writer = writers.next();
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ImageOutputStream output = new MemoryCacheImageOutputStream(bytes)) {
      ImageWriteParam how = writer.getDefaultWriteParam();
      how.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
      how.setCompressionType("Lossy");
      how.setCompressionQuality(QUALITY);
      writer.setOutput(output);
      writer.write(null, new IIOImage(picture, null, null), how);
    } finally {
      writer.dispose();
    }
    return bytes.toByteArray();
  }
}
