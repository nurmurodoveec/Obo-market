package uz.obo.platform.media.infrastructure;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Optional;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.media.application.ImageStore;
import uz.obo.platform.media.application.MediaSettings;

/**
 * Images as files in one directory, the way the running system stores them. Only plain files
 * directly in that directory are read: never a link, never a path with a directory in it.
 */
@Component
class LocalImageStore implements ImageStore {

  private static final Logger log = LoggerFactory.getLogger(LocalImageStore.class);
  private static final Pattern KEY =
      Pattern.compile(
          "[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}\\.(webp|png)");

  private final Optional<Path> root;

  LocalImageStore(MediaSettings settings) {
    this.root = settings.root();
  }

  @Override
  public Optional<byte[]> read(String key) {
    if (key == null || !KEY.matcher(key).matches()) {
      throw new IllegalArgumentException("Not an image key");
    }
    Path directory = root.orElseThrow(() -> new ApplicationException(ErrorCode.MEDIA_UNAVAILABLE));
    Path file = directory.resolve(key);
    try {
      BasicFileAttributes attributes =
          Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
      if (!attributes.isRegularFile() || attributes.size() > MAX_BYTES) {
        throw new IOException("Not a readable image file");
      }
      try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
        byte[] bytes = in.readNBytes(MAX_BYTES + 1);
        if (bytes.length > MAX_BYTES) {
          throw new IOException("Image exceeds its limit");
        }
        return Optional.of(bytes);
      }
    } catch (NoSuchFileException missing) {
      return Optional.empty();
    } catch (IOException unreadable) {
      log.error("Image storage could not be read", unreadable);
      throw new ApplicationException(ErrorCode.MEDIA_UNAVAILABLE);
    }
  }
}
