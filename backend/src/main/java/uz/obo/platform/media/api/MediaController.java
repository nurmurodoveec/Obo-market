package uz.obo.platform.media.api;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.web.QueryParams;
import uz.obo.platform.media.application.ProductPhotos;

/** Product photos, for anyone. Contract: {@code api/openapi/catalog.yaml}. */
@RestController
class MediaController {

  private static final int MAX_KEY_LENGTH = 80;
  private static final MediaType WEBP = MediaType.parseMediaType("image/webp");

  /** A photo never changes under its key, so whoever has it may keep it. */
  private static final String KEEP_FOR_GOOD = "public, max-age=31536000, immutable";

  private final ProductPhotos photos;

  MediaController(ProductPhotos photos) {
    this.photos = photos;
  }

  @GetMapping("/api/media/{key}")
  ResponseEntity<byte[]> photo(
      @PathVariable String key,
      @RequestParam MultiValueMap<String, String> query,
      HttpServletResponse response) {
    QueryParams.of(query);
    if (key.length() > MAX_KEY_LENGTH) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST);
    }
    byte[] photo = photos.read(key);
    // Every API response starts as "no-store"; this one answer replaces that.
    response.setHeader(HttpHeaders.CACHE_CONTROL, KEEP_FOR_GOOD);
    return ResponseEntity.ok()
        .contentType(WEBP)
        .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().build().toString())
        .body(photo);
  }
}
