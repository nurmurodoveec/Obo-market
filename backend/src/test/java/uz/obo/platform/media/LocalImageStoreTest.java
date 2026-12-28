package uz.obo.platform.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.abort;
import static uz.obo.platform.testing.Failures.assertFailsWith;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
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
import uz.obo.platform.media.application.WritableImageStore;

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
    link(root.resolve(KEY), outside);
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
  @Test
  void writesANewImageThatOnlyItsOwnerMayRead() throws IOException {
    WritableImageStore writable = (WritableImageStore) store;

    writable.write(KEY, new byte[] {4, 5, 6});

    assertThat(Files.readAllBytes(root.resolve(KEY))).isEqualTo(new byte[] {4, 5, 6});
    assertThat(store.read(KEY)).hasValue(new byte[] {4, 5, 6});
    assertThat(writable.isConfigured()).isTrue();
    if (root.getFileSystem().supportedFileAttributeViews().contains("posix")) {
      assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(root.resolve(KEY))))
          .isEqualTo("rw-------");
    }
  }

  @Test
  void neverWritesOverAnImage() throws IOException {
    WritableImageStore writable = (WritableImageStore) store;
    writable.write(KEY, new byte[] {1});

    assertFailsWith(ErrorCode.MEDIA_UNAVAILABLE, () -> writable.write(KEY, new byte[] {2}));
    assertThat(Files.readAllBytes(root.resolve(KEY))).isEqualTo(new byte[] {1});
  }

  @Test
  void doesNotWriteThroughALinkWaitingUnderTheKey() throws IOException {
    WritableImageStore writable = (WritableImageStore) store;
    Path outside = root.resolveSibling("target-" + root.getFileName());
    link(root.resolve(KEY), outside);

    assertFailsWith(ErrorCode.MEDIA_UNAVAILABLE, () -> writable.write(KEY, new byte[] {7}));
    assertThat(outside).doesNotExist();
  }

  @Test
  void refusesToWriteAnEmptyOrOversizedImageOrUnderAnotherName() {
    WritableImageStore writable = (WritableImageStore) store;

    assertThatThrownBy(() -> writable.write(KEY, new byte[0]))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> writable.write(KEY, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> writable.write(KEY, new byte[ImageStore.MAX_BYTES + 1]))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> writable.write("../" + KEY, new byte[] {1}))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> writable.delete("sub/" + KEY))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(root).isEmptyDirectory();
  }

  @Test
  void createsItsDirectoryAtTheFirstWriteForItsOwnerOnly() throws IOException {
    Path fresh = root.resolve("not/yet/there");
    WritableImageStore writable = (WritableImageStore) storeAt(fresh.toString());

    writable.write(KEY, new byte[] {1});

    assertThat(fresh.resolve(KEY)).isRegularFile();
    if (root.getFileSystem().supportedFileAttributeViews().contains("posix")) {
      assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(fresh)))
          .isEqualTo("rwx------");
    }
  }

  @Test
  void deletesAnImageAndDoesNotMindOneThatIsNotThere() throws IOException {
    WritableImageStore writable = (WritableImageStore) store;
    Path other = Files.write(root.resolve(KEY.replace(".png", ".webp")), new byte[] {9});
    writable.write(KEY, new byte[] {1});

    writable.delete(KEY);
    writable.delete(KEY);

    assertThat(root.resolve(KEY)).doesNotExist();
    assertThat(other).exists();
  }

  @Test
  void withoutADirectoryItIsNotConfiguredAndWritesNothing() {
    WritableImageStore none = (WritableImageStore) storeAt("");

    assertThat(none.isConfigured()).isFalse();
    assertFailsWith(ErrorCode.MEDIA_UNAVAILABLE, () -> none.write(KEY, new byte[] {1}));
    assertFailsWith(ErrorCode.MEDIA_UNAVAILABLE, () -> none.delete(KEY));
  }

  private static ImageStore storeAt(String localRoot) {
    try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
      context.registerBean(MediaSettings.class, () -> new MediaSettings(localRoot));
      context.scan("uz.obo.platform.media.infrastructure");
      context.refresh();
      return context.getBean(ImageStore.class);
    }
  }

  /**
   * A symbolic link, where this machine lets this user make one. Windows refuses it to an ordinary
   * account; the test is then reported as skipped rather than as failed, because what it checks
   * (that a link is never followed) cannot be set up there.
   */
  private static void link(Path link, Path target) throws IOException {
    try {
      Files.createSymbolicLink(link, target);
    } catch (FileSystemException | UnsupportedOperationException refused) {
      abort("this machine does not let this user create symbolic links: " + refused.getMessage());
    }
  }
}
