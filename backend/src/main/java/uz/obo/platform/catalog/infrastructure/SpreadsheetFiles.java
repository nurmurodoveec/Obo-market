package uz.obo.platform.catalog.infrastructure;

import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Component;
import uz.obo.platform.catalog.domain.importing.ImportFiles;
import uz.obo.platform.catalog.domain.importing.SheetLine;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;

/** Import files as people make them: CSV saved as UTF-8, or an XLSX workbook with one sheet. */
@Component
class SpreadsheetFiles implements ImportFiles {

  @Override
  public List<SheetLine> lines(String filename, byte[] file) {
    String name = filename.toLowerCase(Locale.ROOT);
    if (name.endsWith(".csv")) {
      return CsvLines.read(file);
    }
    if (name.endsWith(".xlsx")) {
      return XlsxSheet.read(XlsxArchive.open(file));
    }
    throw refused("Only CSV and XLSX imports are supported");
  }

  static ApplicationException refused(String why) {
    return new ApplicationException(ErrorCode.INVALID_IMPORT_FILE, why);
  }
}
