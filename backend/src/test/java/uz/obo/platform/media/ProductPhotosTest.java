package uz.obo.platform.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static uz.obo.platform.testing.Failures.assertFailsWith;

import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.media.application.ImageStore;
import uz.obo.platform.media.application.PhotoEncoder;
import uz.obo.platform.media.application.ProductPhotos;
import uz.obo.platform.media.application.ProductPhotos.StoredPhoto;
import uz.obo.platform.media.application.WritableImageStore;

/** Taking an uploaded product photo in, keeping it and handing it out. */
class ProductPhotosTest {

  private static final byte[] WEBP = {'R', 'I', 'F', 'F', 4, 0, 0, 0, 'W', 'E', 'B', 'P', 1};
  private static final String UPLOAD = Base64.getEncoder().encodeToString(new byte[] {1, 2, 3});
  private static final String KEY = "0f0e0d0c-0b0a-4908-8706-050403020100.webp";

  private final MemoryStore store = new MemoryStore();
  private final List<byte[]> encoded = new ArrayList<>();
  private PhotoEncoder encoder =
      original -> {
        encoded.add(original);
        return WEBP;
      };

  @Test
  void storesTheReEncodedPictureUnderANewKeyAndSaysWhereItIsServed() {
    StoredPhoto photo = photos().store("Vafli.JPG", UPLOAD);

    assertThat(photo.key())
        .matches("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}\\.webp");
    assertThat(photo.url()).isEqualTo("/api/media/" + photo.key());
    assertThat(photo.mimeType()).isEqualTo("image/webp");
    assertThat(photo.sizeBytes()).isEqualTo(WEBP.length);
    assertThat(store.files).containsOnlyKeys(photo.key());
    assertThat(store.files.get(photo.key())).isEqualTo(WEBP);
    assertThat(encoded).containsExactly(new byte[] {1, 2, 3});
    // another upload of the same file is another photo
    assertThat(photos().store("vafli.jpg", UPLOAD).key()).isNotEqualTo(photo.key());
  }

  @ParameterizedTest
  @ValueSource(strings = {"a.jpg", "a.jpeg", "a.JPEG", "a.png", "a.webp", "два слова.PnG", ".jpg"})
  void takesTheNamesOfPictureFiles(String filename) {
    assertThat(photos().store(filename, UPLOAD).sizeBytes()).isEqualTo(WEBP.length);
  }

  @ParameterizedTest
  @ValueSource(strings = {"a.gif", "a.svg", "a.jpg.exe", "jpg", "a.jpg ", "a.webp\n", "a.pngx", ""})
  void refusesAFileThatIsNotNamedAsAPicture(String filename) {
    assertThatThrownBy(() -> photos().store(filename, UPLOAD))
        .isInstanceOfSatisfying(
            ApplicationException.class,
            refused -> {
              assertThat(refused.code()).isEqualTo(ErrorCode.INVALID_IMAGE);
              assertThat(refused.getMessage())
                  .isEqualTo("Only JPEG, PNG and WebP images are supported");
            });
    assertThat(encoded).isEmpty();
    assertThat(store.files).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"dir/a.jpg", "dir\\a.jpg", "c:a.jpg", "a\u0000.jpg", "a\u007f.jpg", "tab\t.jpg"})
  void refusesANameWithAPathOrAControlCharacterInIt(String filename) {
    assertFailsWith(ErrorCode.INVALID_UPLOAD, () -> photos().store(filename, UPLOAD));
    assertThat(encoded).isEmpty();
  }

  @Test
  void refusesANameLongerThanAHundredAndSixtyCharacters() {
    assertThat(photos().store("x".repeat(156) + ".jpg", UPLOAD)).isNotNull();
    assertFailsWith(
        ErrorCode.INVALID_UPLOAD, () -> photos().store("x".repeat(157) + ".jpg", UPLOAD));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "AQI", // not a multiple of four
        "AQID====",
        "AQ=D",
        "A-_D", // the URL alphabet
        "AQ I",
        "AQID\n",
        "AR==", // decodes, but is not how that byte is spelled
        "===="
      })
  void refusesWhatIsNotTheOneBase64SpellingOfAFile(String contentBase64) {
    assertFailsWith(ErrorCode.INVALID_UPLOAD, () -> photos().store("a.jpg", contentBase64));
    assertThat(encoded).isEmpty();
    assertThat(store.files).isEmpty();
  }

  @Test
  void takesAFileOfUpToFiveMebibytesAndNoMore() {
    String largest = Base64.getEncoder().encodeToString(new byte[5 * 1024 * 1024]);
    String tooLarge = Base64.getEncoder().encodeToString(new byte[5 * 1024 * 1024 + 1]);

    assertThat(photos().store("a.jpg", largest)).isNotNull();
    assertFailsWith(ErrorCode.INVALID_UPLOAD, () -> photos().store("a.jpg", tooLarge));
    assertThat(encoded).hasSize(1);
  }

  @Test
  void aPictureThatCannotBeEncodedLeavesNothingBehind() {
    encoder =
        original -> {
          throw new ApplicationException(ErrorCode.INVALID_IMAGE);
        };

    assertFailsWith(ErrorCode.INVALID_IMAGE, () -> photos().store("a.jpg", UPLOAD));
    assertThat(store.files).isEmpty();
  }

  @Test
  void refusesAnEncodedPictureThatIsEmptyOrLargerThanWhatIsEverStored() {
    encoder = original -> new byte[0];
    assertFailsWith(ErrorCode.INVALID_IMAGE, () -> photos().store("a.jpg", UPLOAD));
    encoder = original -> new byte[ImageStore.MAX_BYTES + 1];
    assertFailsWith(ErrorCode.INVALID_IMAGE, () -> photos().store("a.jpg", UPLOAD));
    encoder = original -> new byte[ImageStore.MAX_BYTES];
    assertThat(photos().store("a.jpg", UPLOAD).sizeBytes()).isEqualTo(ImageStore.MAX_BYTES);
    assertThat(store.files).hasSize(1);
  }

  @Test
  void saysSoBeforeAnyWorkWhenThereIsNoImageStorage() {
    store.configured = false;

    assertThatThrownBy(() -> photos().store("a.gif", "not base64"))
        .isInstanceOfSatisfying(
            ApplicationException.class,
            refused -> {
              assertThat(refused.code()).isEqualTo(ErrorCode.MEDIA_UNAVAILABLE);
              assertThat(refused.getMessage()).isEqualTo("Image storage is not configured");
            });
    assertThat(encoded).isEmpty();
  }

  @Test
  void saysStorageIsUnavailableWhenThePictureCannotBeWritten() {
    store.broken = true;

    assertThatThrownBy(() -> photos().store("a.jpg", UPLOAD))
        .isInstanceOfSatisfying(
            ApplicationException.class,
            refused -> {
              assertThat(refused.code()).isEqualTo(ErrorCode.MEDIA_UNAVAILABLE);
              assertThat(refused.getMessage())
                  .isEqualTo("Image storage is temporarily unavailable");
            });
  }

  @Test
  void worksOnTwoUploadsAtOnceAndTellsTheThirdToComeBack() throws Exception {
    CountDownLatch bothAtWork = new CountDownLatch(2);
    CountDownLatch finish = new CountDownLatch(1);
    encoder =
        original -> {
          bothAtWork.countDown();
          await(finish);
          return WEBP;
        };
    ProductPhotos photos = photos();
    ExecutorService uploads = Executors.newFixedThreadPool(2);
    try {
      Future<StoredPhoto> first = uploads.submit(() -> photos.store("a.jpg", UPLOAD));
      Future<StoredPhoto> second = uploads.submit(() -> photos.store("b.jpg", UPLOAD));
      assertThat(bothAtWork.await(5, TimeUnit.SECONDS)).isTrue();

      // refused before its name or content is even looked at
      assertFailsWith(ErrorCode.MEDIA_BUSY, () -> photos.store("c.gif", "not base64"));

      finish.countDown();
      assertThat(first.get(5, TimeUnit.SECONDS).key())
          .isNotEqualTo(second.get(5, TimeUnit.SECONDS).key());
      // and once they are done there is room again, also after a refused picture
      encoder = original -> WEBP;
      assertFailsWith(ErrorCode.INVALID_IMAGE, () -> photos.store("c.gif", UPLOAD));
      assertFailsWith(ErrorCode.INVALID_UPLOAD, () -> photos.store("c.jpg", "AQI"));
      assertThat(photos.store("c.jpg", UPLOAD)).isNotNull();
      assertThat(photos.store("d.jpg", UPLOAD)).isNotNull();
    } finally {
      finish.countDown();
      uploads.shutdownNow();
    }
  }

  @Test
  void discardsAPhotoNothingRefersToAndDoesNotMindIfItCannot() {
    ProductPhotos photos = photos();
    StoredPhoto photo = photos.store("a.jpg", UPLOAD);

    photos.discard(photo);
    assertThat(store.files).isEmpty();

    StoredPhoto another = photos.store("a.jpg", UPLOAD);
    store.broken = true;
    photos.discard(another);
    assertThat(store.files).containsOnlyKeys(another.key());
  }

  @Test
  void handsOutAStoredPhoto() {
    store.files.put(KEY, WEBP);

    assertThat(photos().read(KEY)).isEqualTo(WEBP);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "0f0e0d0c-0b0a-4908-8706-050403020100.png", // the payment QR is not a product photo
        "0F0E0D0C-0B0A-4908-8706-050403020100.webp",
        "0f0e0d0c-0b0a-1908-8706-050403020100.webp",
        "../0f0e0d0c-0b0a-4908-8706-050403020100.webp",
        "photo.webp",
        ""
      })
  void answersNotFoundForAnyKeyThatIsNotAProductPhotos(String key) {
    store.files.put(key, WEBP);

    assertThatThrownBy(() -> photos().read(key))
        .isInstanceOfSatisfying(
            ApplicationException.class,
            missing -> {
              assertThat(missing.code()).isEqualTo(ErrorCode.NOT_FOUND);
              assertThat(missing.getMessage()).isEqualTo("The image was not found");
            });
    assertThat(store.reads).isZero();
  }

  @Test
  void answersNotFoundForAPhotoThatIsNotThere() {
    assertFailsWith(ErrorCode.NOT_FOUND, () -> photos().read(KEY));
    assertFailsWith(ErrorCode.NOT_FOUND, () -> photos().read(null));
  }

  @Test
  void neverHandsOutWhatIsNotAWebpPicture() {
    for (byte[] file :
        new byte[][] {
          "<html>".getBytes(java.nio.charset.StandardCharsets.US_ASCII),
          {'R', 'I', 'F', 'F', 4, 0, 0, 0, 'W', 'A', 'V', 'E'},
          {'R', 'I', 'F', 'F', 4, 0, 0, 0, 'W', 'E', 'B'},
          {'r', 'i', 'f', 'f', 4, 0, 0, 0, 'W', 'E', 'B', 'P'}
        }) {
      store.files.put(KEY, file);
      assertThatThrownBy(() -> photos().read(KEY))
          .isInstanceOfSatisfying(
              ApplicationException.class,
              refused -> {
                assertThat(refused.code()).isEqualTo(ErrorCode.MEDIA_UNAVAILABLE);
                assertThat(refused.getMessage())
                    .isEqualTo("Image storage is temporarily unavailable");
              });
    }
  }

  @Test
  void saysStorageIsUnavailableWhenItCannotBeReadOrIsNotThere() {
    store.files.put(KEY, WEBP);
    store.broken = true;
    assertFailsWith(ErrorCode.MEDIA_UNAVAILABLE, () -> photos().read(KEY));

    store.configured = false;
    assertThatThrownBy(() -> photos().read(KEY))
        .isInstanceOfSatisfying(
            ApplicationException.class,
            refused ->
                assertThat(refused.getMessage()).isEqualTo("Image storage is not configured"));
    // but a key that is no product photo's is not found, storage or not
    assertFailsWith(ErrorCode.NOT_FOUND, () -> photos().read("photo.webp"));
  }

  private ProductPhotos photos() {
    try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
      context.registerBean(WritableImageStore.class, () -> store);
      context.registerBean(PhotoEncoder.class, () -> original -> encoder.toWebp(original));
      context.register(ProductPhotos.class);
      context.refresh();
      return context.getBean(ProductPhotos.class);
    }
  }

  private static void await(CountDownLatch latch) {
    try {
      latch.await(10, TimeUnit.SECONDS);
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
    }
  }

  /** Image storage that is a map. */
  private static final class MemoryStore implements WritableImageStore {
    final Map<String, byte[]> files = new HashMap<>();
    boolean configured = true;
    boolean broken;
    int reads;

    @Override
    public boolean isConfigured() {
      return configured;
    }

    @Override
    public synchronized void write(String key, byte[] image) {
      failIfBroken();
      if (files.putIfAbsent(key, image) != null) {
        throw new IllegalStateException("written twice");
      }
    }

    @Override
    public synchronized void delete(String key) {
      failIfBroken();
      files.remove(key);
    }

    @Override
    public synchronized Optional<byte[]> read(String key) {
      reads++;
      failIfBroken();
      return Optional.ofNullable(files.get(key));
    }

    private void failIfBroken() {
      if (broken) {
        throw new ApplicationException(ErrorCode.MEDIA_UNAVAILABLE);
      }
    }
  }
}
