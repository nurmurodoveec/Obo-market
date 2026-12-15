package uz.obo.platform.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.media.application.ImageStore;
import uz.obo.platform.media.application.MediaSettings;

/** Images as files in one directory. */
class LocalImageStoreTest {

  private static final String KEY = "0f0e0d0c-0b0a-4908-8706-050403020100.png";

  @TempDir Path root;
  ImageStore store;

  @BeforeEach
  void setUp() {
    store = storeAt(root.toString());
  }

  @Test
  void readsAnImageByItsKey() throws IOException {
    Files.write(root.resolve(KEY), new byte[] {1, 2, 3});

    assertThat(store.read(KEY)).hasValue(new byte[] {1, 2, 3});
    assertThat(store.read(KEY.replace(".png", ".webp"))).isEmpty();
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(
      strings = {
        "",
        "photo.png",
        "../0f0e0d0c-0b0a-4908-8706-050403020100.png",
        "sub/0f0e0d0c-0b0a-4908-8706-050403020100.png",
        "0F0E0D0C-0B0A-4908-8706-050403020100.png",
        "0f0e0d0c-0b0a-4908-8706-050403020100.svg",
        "0f0e0d0c-0b0a-4908-8706-050403020100.png\u0000.webp"
      })
  void refusesAnythingThatIsNotAKeyItHandsOut(String key) {
    assertThatThrownBy(() -> store.read(key)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void doesNotFollowLinksOrReadDirectories() throws IOException {
    Path outside = Files.write(root.resolveSibling("secret-" + root.getFileName()), new byte[] {9});
    Files.createSymbolicLink(root.resolve(KEY), outside);
    String directory = KEY.replace(".png", ".webp");
    Files.createDirectory(root.resolve(directory));

    assertUnavailable(() -> store.read(KEY));
    assertUnavailable(() -> store.read(directory));
    Files.delete(outside);
  }

  @Test
  void refusesAFileLargerThanAnImageMayBe() throws IOException {
    Files.write(root.resolve(KEY), new byte[ImageStore.MAX_BYTES + 1]);

    assertUnavailable(() -> store.read(KEY));
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", "  "})
  void withoutADirectoryThereIsNoImageStorage(String unset) {
    assertUnavailable(() -> storeAt(unset).read(KEY));
  }

  @Test
  void theDirectoryMustBeAbsolute() {
    assertThatThrownBy(() -> new MediaSettings("media"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("OBO_MEDIA_LOCAL_ROOT");
  }

  private static void assertUnavailable(Runnable reading) {
    assertThatThrownBy(reading::run)
        .isInstanceOfSatisfying(
            ApplicationException.class,
            failure -> assertThat(failure.code()).isEqualTo(ErrorCode.MEDIA_UNAVAILABLE));
  }

  /** The store as the application builds it; its class is internal to the media module. */
  private static ImageStore storeAt(String localRoot) {
    try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
      context.registerBean(MediaSettings.class, () -> new MediaSettings(localRoot));
      context.scan("uz.obo.platform.media.infrastructure");
      context.refresh();
      return context.getBean(ImageStore.class);
    }
  }
}
