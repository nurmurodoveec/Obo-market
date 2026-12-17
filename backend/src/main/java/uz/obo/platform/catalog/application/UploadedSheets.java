package uz.obo.platform.catalog.application;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.Semaphore;
import org.springframework.stereotype.Component;
import uz.obo.platform.catalog.domain.importing.ImportFiles;
import uz.obo.platform.catalog.domain.importing.ImportSheet;
import uz.obo.platform.catalog.domain.importing.SheetRow;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.upload.UploadedFile;

/**
 * Reads uploaded import files, a few at a time. Unpacking a spreadsheet takes memory and processor
 * time far beyond the size of the upload, so the next file waits its turn by being told to come
 * back, not by queueing up inside the server.
 */
@Component
class UploadedSheets {

  /** The largest file that may be uploaded, in bytes. */
  static final int MAX_FILE_BYTES = 5 * 1024 * 1024;

  /** How many files are read at once. */
  private static final int WORKING_AT_ONCE = 2;

  private final ImportFiles files;
  private final Semaphore working = new Semaphore(WORKING_AT_ONCE);

  UploadedSheets(ImportFiles files) {
    this.files = files;
  }

  /**
   * An uploaded file, read.
   *
   * @param rows its product rows, each checked as far as the file alone allows
   * @param sourceHash the SHA-256 of the file, to tell later which file a review was of
   */
  record Sheet(List<SheetRow> rows, String sourceHash) {}

  /**
   * @param filename the name the file had on the uploader's device
   * @param contentBase64 the file, in canonical base64
   * @throws ApplicationException {@code IMPORT_BUSY} when too many files are being read; {@code
   *     INVALID_UPLOAD} when the name or the encoding is not acceptable; {@code
   *     INVALID_IMPORT_FILE} when the file as a whole cannot be imported
   */
  Sheet read(String filename, String contentBase64) {
    if (!working.tryAcquire()) {
      throw new ApplicationException(ErrorCode.IMPORT_BUSY);
    }
    try {
      byte[] file = UploadedFile.decode(filename, contentBase64, MAX_FILE_BYTES);
      return new Sheet(ImportSheet.read(files.lines(filename, file)), sha256(file));
    } finally {
      working.release();
    }
  }

  private static String sha256(byte[] file) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }
}
