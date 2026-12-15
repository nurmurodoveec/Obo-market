package uz.obo.platform.media.application;

import java.nio.file.Path;
import java.util.Optional;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where stored images live ({@code obo.media.*}).
 *
 * @param localRoot the absolute directory that holds the image files, or blank when this
 *     installation has no image storage
 */
@ConfigurationProperties("obo.media")
public record MediaSettings(String localRoot) {

  public MediaSettings {
    if (localRoot != null && !localRoot.isBlank() && !Path.of(localRoot).isAbsolute()) {
      throw new IllegalArgumentException(
          "obo.media.local-root (OBO_MEDIA_LOCAL_ROOT) must be an absolute directory");
    }
  }

  public Optional<Path> root() {
    return Optional.ofNullable(localRoot).filter(root -> !root.isBlank()).map(Path::of);
  }
}
