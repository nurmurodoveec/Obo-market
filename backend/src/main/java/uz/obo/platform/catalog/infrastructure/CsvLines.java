package uz.obo.platform.catalog.infrastructure;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import uz.obo.platform.catalog.domain.importing.ImportSheet;
import uz.obo.platform.catalog.domain.importing.SheetLine;
import uz.obo.platform.common.error.ApplicationException;

/**
 * Comma-separated text, UTF-8, as spreadsheet programs save it: a cell with a comma, a quote or a
 * line break in it is wrapped in quotes, and a quote inside it is doubled.
 */
final class CsvLines {

  /** The longest a single record may be, in characters. */
  private static final int MAX_RECORD_LENGTH = 128 * 1024;

  private final String text;
  private int at;
  private int lineNumber = 1;

  private CsvLines(String text) {
    this.text = text;
    this.at = text.startsWith("\uFEFF") ? 1 : 0;
  }

  /**
   * @return the records that hold anything, each with the number of the line it starts on; reading
   *     stops as soon as there are more than an import may have
   * @throws ApplicationException {@code INVALID_IMPORT_FILE}
   */
  static List<SheetLine> read(byte[] file) {
    String text;
    try {
      text =
          StandardCharsets.UTF_8
              .newDecoder()
              .onMalformedInput(CodingErrorAction.REPORT)
              .onUnmappableCharacter(CodingErrorAction.REPORT)
              .decode(ByteBuffer.wrap(file))
              .toString();
    } catch (CharacterCodingException notUtf8) {
      throw SpreadsheetFiles.refused("CSV must use UTF-8 encoding");
    }
    CsvLines csv = new CsvLines(text);
    List<SheetLine> lines = new ArrayList<>();
    while (csv.at < text.length() && lines.size() <= ImportSheet.MAX_ROWS + 1) {
      int startsOn = csv.lineNumber;
      List<String> cells = csv.record();
      // Spreadsheet programs save the empty rows of a formatted area as lines of commas.
      if (cells.stream().anyMatch(cell -> !cell.isBlank())) {
        lines.add(new SheetLine(startsOn, cells));
      }
    }
    return lines;
  }

  /** Reads one record and whatever ends it. */
  private List<String> record() {
    List<String> cells = new ArrayList<>();
    int startedAt = at;
    while (true) {
      cells.add(at < text.length() && text.charAt(at) == '"' ? quoted() : plain());
      if (at - startedAt > MAX_RECORD_LENGTH) {
        throw malformed();
      }
      if (at >= text.length()) {
        return cells;
      }
      char next = text.charAt(at++);
      if (next == ',') {
        continue;
      }
      if (next == '\r' && at < text.length() && text.charAt(at) == '\n') {
        at++;
      }
      lineNumber++;
      return cells;
    }
  }

  /** A cell written as it is: everything up to the next comma or the end of the line. */
  private String plain() {
    int from = at;
    while (at < text.length() && ",\r\n".indexOf(text.charAt(at)) < 0) {
      // A quote belongs at the start of a cell or nowhere.
      if (text.charAt(at) == '"') {
        throw malformed();
      }
      at++;
    }
    return text.substring(from, at);
  }

  /** A cell wrapped in quotes; ends just after its closing quote. */
  private String quoted() {
    StringBuilder cell = new StringBuilder();
    at++;
    while (true) {
      if (at >= text.length()) {
        throw malformed();
      }
      char next = text.charAt(at++);
      if (next == '\n' || next == '\r' && !(at < text.length() && text.charAt(at) == '\n')) {
        lineNumber++;
      }
      if (next != '"') {
        cell.append(next);
      } else if (at < text.length() && text.charAt(at) == '"') {
        cell.append('"');
        at++;
      } else {
        break;
      }
    }
    if (at < text.length() && ",\r\n".indexOf(text.charAt(at)) < 0) {
      throw malformed();
    }
    return cell.toString();
  }

  private static ApplicationException malformed() {
    return SpreadsheetFiles.refused("CSV structure is invalid");
  }
}
