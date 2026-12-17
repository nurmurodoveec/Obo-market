package uz.obo.platform.catalog.domain.importing;

import java.util.List;

/** Reading the table out of an uploaded import file: CSV, or a spreadsheet with one sheet. */
public interface ImportFiles {

  /**
   * @param filename the name the file had on the uploader's device; its ending says what it is
   * @return the lines that hold anything, top to bottom, the first being the column names
   * @throws uz.obo.platform.common.error.ApplicationException {@code INVALID_IMPORT_FILE} when the
   *     file is of another kind, cannot be read, holds anything but text and whole numbers, or is
   *     larger than an import may be
   */
  List<SheetLine> lines(String filename, byte[] file);
}
