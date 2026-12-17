package uz.obo.platform.media.infrastructure;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Optional;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.media.application.MediaSettings;
import uz.obo.platform.media.application.WritableImageStore;

/**
 * Images as files in one directory, the way the running system stores them. Only plain files
 * directly in that directory are read or written: never a link, never a path with a directory in
 * it.
 */
@Component
class LocalImageStore implements WritableImageStore {

  private static final Logger log = LoggerFactory.getLogger(LocalImageStore.class);
  private static final Pattern KEY =
      Pattern.compile(
          "[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}\\.(webp|png)");

  private final Optional<Path> root;

  LocalImageStore(MediaSettings settings) {
    this.root = settings.root();
  }

  @Override
  public boolean isConfigured() {
    return root.isPresent();
  }

  @Override
  public void write(String key, byte[] image) {
    Path file = fileOf(key);
    if (image == null || image.length == 0 || image.length > MAX_BYTES) {
      throw new IllegalArgumentException("Not a storable image");
    }
    try {
      Path directory = file.getParent();
      if (Files.notExists(directory, LinkOption.NOFOLLOW_LINKS)) {
        Files.createDirectories(directory);
        restrict(directory, "rwx------");
      }
      if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
        throw new IOException("The image directory is not a plain directory");
      }
      // CREATE_NEW: an image that exists is never written over, whatever is behind its name.
      Files.write(file, image, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
      restrict(file, "rw-------");
    } catch (IOException unwritable) {
      log.error("Image storage could not be written", unwritable);
      throw new ApplicationException(ErrorCode.MEDIA_UNAVAILABLE);
    }
  }

  @Override
  public void delete(String key) {
    Path file = fileOf(key);
    try {
      Files.deleteIfExists(file);
    } catch (IOException undeletable) {
      log.error("A stored image could not be removed", undeletable);
      throw new ApplicationException(ErrorCode.MEDIA_UNAVAILABLE);
    }
  }

  /** Only the owner of the files reads them; where the file system has no such notion, nothing. */
  private static void restrict(Path path, String permissions) throws IOException {
    if (path.getFileSystem().supportedFileAttributeViews().contains("posix")) {
      Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(permissions));
    }
  }

  private Path fileOf(String key) {
    if (key == null || !KEY.matcher(key).matches()) {
      throw new IllegalArgumentException("Not an image key");
    }
    return root.orElseThrow(() -> new ApplicationException(ErrorCode.MEDIA_UNAVAILABLE))
        .resolve(key);
  }

  @Override
  public Optional<byte[]> read(String key) {
    Path file = fileOf(key);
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
