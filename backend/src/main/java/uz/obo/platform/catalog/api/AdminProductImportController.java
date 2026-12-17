package uz.obo.platform.catalog.api;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uz.obo.platform.catalog.api.CatalogAdminRequests.ImportUpload;
import uz.obo.platform.catalog.application.CatalogImportService;
import uz.obo.platform.common.web.MaxBody;
import uz.obo.platform.common.web.QueryParams;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.RequireAdministrator;

/**
 * Bringing products in from a file: the template to fill in, the review of an uploaded file, and
 * applying what was reviewed. Contract: {@code api/openapi/catalog.yaml}.
 */
@RestController
@RequestMapping("/api/admin/products/import")
class AdminProductImportController {

  /** A file of five mebibytes in base64, with room for the rest of the body. */
  private static final long MAX_UPLOAD_BODY_BYTES = 8 * 1024 * 1024;

  private static final MediaType CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

  private final CatalogImportService imports;

  AdminProductImportController(CatalogImportService imports) {
    this.imports = imports;
  }

  /** The column names and no rows, as a CSV file to download. */
  @GetMapping("/template")
  @RequireAdministrator
  ResponseEntity<byte[]> template(
      AuthenticatedSession session, @RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    return ResponseEntity.ok()
        .contentType(CSV)
        .header(
            HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"obo-products-template.csv\"")
        .body(imports.template(session).getBytes(StandardCharsets.UTF_8));
  }

  /** Reads an uploaded CSV or XLSX file and answers what applying it would do. Saves no product. */
  @PostMapping("/preview")
  @MaxBody(MAX_UPLOAD_BODY_BYTES)
  @RequireAdministrator
  CatalogImportResponses.Preview preview(
      AuthenticatedSession session,
      @RequestBody Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    ImportUpload upload = CatalogAdminRequests.importUpload(body);
    return CatalogImportResponses.Preview.of(
        imports.review(session, upload.filename(), upload.contentBase64()));
  }

  /** Saves a reviewed file: every row or none. */
  @PostMapping("/apply")
  @RequireAdministrator
  CatalogImportResponses.Applied apply(
      AuthenticatedSession session,
      @RequestBody Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    return CatalogImportResponses.Applied.of(
        imports.apply(session, CatalogAdminRequests.previewToken(body)));
  }
}
