package uz.obo.platform.catalog.infrastructure;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import uz.obo.platform.catalog.domain.importing.ImportSheet;
import uz.obo.platform.catalog.domain.importing.SheetLine;
import uz.obo.platform.catalog.infrastructure.XlsxArchive.Parts;
import uz.obo.platform.common.error.ApplicationException;

/**
 * The one worksheet of an XLSX workbook as a table of text.
 *
 * <p>A cell may hold text or a whole number. Anything a spreadsheet program computes or interprets
 * is refused with the whole file, because what such a cell shows is not what the file says: a
 * formula, a date (a number shown as a date), a true/false value, an error value, a number with a
 * fraction. How a cell looks (bold, coloured, part of its text in another font) does not matter.
 */
final class XlsxSheet {

  private static final String SHARED_STRINGS = "xl/sharedStrings.xml";
  private static final String STYLES = "xl/styles.xml";

  /** A full import has this many cells; a workbook with more texts than that is not one. */
  private static final int MAX_TEXTS = ImportSheet.MAX_COLUMNS * (ImportSheet.MAX_ROWS + 1);

  /** The largest whole number a spreadsheet program stores exactly. */
  private static final BigDecimal LARGEST_EXACT = BigDecimal.valueOf(9_007_199_254_740_991L);

  private static final Pattern CELL_REFERENCE = Pattern.compile("([A-Za-z]{1,3})([0-9]{1,7})");
  // Number formats that come with every spreadsheet program and show a number as a date or time.
  private static final Set<Integer> BUILT_IN_DATE_FORMATS =
      Set.of(
          14, 15, 16, 17, 18, 19, 20, 21, 22, 27, 28, 29, 30, 31, 32, 33, 34, 35, 36, 45, 46, 47,
          50, 51, 52, 53, 54, 55, 56, 57, 58);
  // What is not a pattern in a number format: [colours and conditions], "literal text", \x.
  private static final Pattern FORMAT_LITERAL = Pattern.compile("\\[[^\\]]*]|\"[^\"]*\"|\\\\.");
  private static final Pattern DATE_PATTERN = Pattern.compile("[ymdhMsb]");

  private XlsxSheet() {}

  /**
   * @return the rows that hold anything, each with its row number in the sheet and as many cells as
   *     the widest row has; reading stops as soon as there are more than an import may have. Empty
   *     cells cost nothing and are not counted: a formatted but empty area is not content
   * @throws ApplicationException {@code INVALID_IMPORT_FILE}
   */
  static List<SheetLine> read(Parts workbook) {
    try {
      List<String> strings = sharedStrings(workbook.byName().get(SHARED_STRINGS));
      List<Boolean> dateStyles = dateStyles(workbook.byName().get(STYLES));
      return rows(workbook.worksheet(), strings, dateStyles);
    } catch (XMLStreamException | NumberFormatException | IndexOutOfBoundsException malformed) {
      throw SpreadsheetFiles.refused("The spreadsheet could not be read");
    }
  }

  /** The texts cells refer to by number. Text in several fonts is its pieces joined. */
  private static List<String> sharedStrings(byte[] part) throws XMLStreamException {
    List<String> strings = new ArrayList<>();
    if (part == null) {
      return strings;
    }
    XMLStreamReader xml = reader(part);
    while (xml.hasNext()) {
      if (xml.next() == XMLStreamConstants.START_ELEMENT && xml.getLocalName().equals("si")) {
        if (strings.size() >= MAX_TEXTS) {
          throw tooLarge();
        }
        strings.add(text(xml, "si"));
      }
    }
    return strings;
  }

  /** For each cell style, by number, whether it shows a number as a date or a time. */
  private static List<Boolean> dateStyles(byte[] part) throws XMLStreamException {
    List<Boolean> styles = new ArrayList<>();
    if (part == null) {
      return styles;
    }
    Map<Integer, String> customFormats = new HashMap<>();
    boolean inCellStyles = false;
    XMLStreamReader xml = reader(part);
    while (xml.hasNext()) {
      int event = xml.next();
      if (event == XMLStreamConstants.END_ELEMENT && xml.getLocalName().equals("cellXfs")) {
        inCellStyles = false;
      }
      if (event != XMLStreamConstants.START_ELEMENT) {
        continue;
      }
      switch (xml.getLocalName()) {
        case "numFmt" ->
            customFormats.put(
                Integer.parseInt(xml.getAttributeValue(null, "numFmtId")),
                String.valueOf(xml.getAttributeValue(null, "formatCode")));
        case "cellXfs" -> inCellStyles = true;
        case "xf" -> {
          if (inCellStyles) {
            String format = xml.getAttributeValue(null, "numFmtId");
            int id = format == null ? 0 : Integer.parseInt(format);
            styles.add(
                BUILT_IN_DATE_FORMATS.contains(id)
                    || customFormats.containsKey(id) && showsADate(customFormats.get(id)));
          }
        }
        default -> {}
      }
    }
    return styles;
  }

  private static boolean showsADate(String formatCode) {
    return DATE_PATTERN.matcher(FORMAT_LITERAL.matcher(formatCode).replaceAll("")).find();
  }

  private static List<SheetLine> rows(byte[] sheet, List<String> strings, List<Boolean> dateStyles)
      throws XMLStreamException {
    TreeMap<Integer, Map<Integer, String>> filled = new TreeMap<>();
    int width = 0;
    int row = 0;
    int column = 0;
    XMLStreamReader xml = reader(sheet);
    while (xml.hasNext() && filled.size() <= ImportSheet.MAX_ROWS + 1) {
      if (xml.next() != XMLStreamConstants.START_ELEMENT) {
        continue;
      }
      if (xml.getLocalName().equals("row")) {
        String number = xml.getAttributeValue(null, "r");
        row = number == null ? row + 1 : Integer.parseInt(number);
        column = 0;
      } else if (xml.getLocalName().equals("c")) {
        String reference = xml.getAttributeValue(null, "r");
        if (reference == null) {
          column++;
        } else {
          Matcher at = CELL_REFERENCE.matcher(reference);
          if (!at.matches() || Integer.parseInt(at.group(2)) != row) {
            throw new NumberFormatException(reference);
          }
          column = columnNumber(at.group(1));
        }
        String value = value(xml, strings, dateStyles);
        if (!value.isBlank()) {
          if (column > ImportSheet.MAX_COLUMNS) {
            throw tooLarge();
          }
          filled.computeIfAbsent(row, r -> new HashMap<>()).put(column, value);
          width = Math.max(width, column);
        }
      }
    }
    List<SheetLine> lines = new ArrayList<>();
    for (Map.Entry<Integer, Map<Integer, String>> line : filled.entrySet()) {
      List<String> texts = new ArrayList<>(Collections.nCopies(width, ""));
      line.getValue().forEach((at, text) -> texts.set(at - 1, text));
      lines.add(new SheetLine(line.getKey(), texts));
    }
    return lines;
  }

  /** What the cell the reader stands on holds, as text; reads to the end of the cell. */
  private static String value(XMLStreamReader xml, List<String> strings, List<Boolean> dateStyles)
      throws XMLStreamException {
    String type = xml.getAttributeValue(null, "t");
    String style = xml.getAttributeValue(null, "s");
    String raw = "";
    String inline = "";
    while (xml.hasNext()) {
      int event = xml.next();
      if (event == XMLStreamConstants.END_ELEMENT && xml.getLocalName().equals("c")) {
        break;
      }
      if (event != XMLStreamConstants.START_ELEMENT) {
        continue;
      }
      switch (xml.getLocalName()) {
        case "v" -> raw = xml.getElementText();
        case "is" -> inline = text(xml, "is");
        case "f" -> throw notPlain();
        default -> {}
      }
    }
    return switch (type == null ? "n" : type) {
      case "s" -> strings.get(Integer.parseInt(raw.strip()));
      case "inlineStr" -> inline;
      case "str" -> raw;
      case "n" -> {
        if (raw.isBlank()) {
          yield "";
        }
        boolean shownAsDate = style != null && dateStyles.get(Integer.parseInt(style));
        BigDecimal number = new BigDecimal(raw.strip());
        if (shownAsDate
            || number.stripTrailingZeros().scale() > 0
            || number.abs().compareTo(LARGEST_EXACT) > 0) {
          throw notPlain();
        }
        yield number.toBigIntegerExact().toString();
      }
      default -> throw notPlain();
    };
  }

  /**
   * The text inside the element the reader stands on: every {@code t} piece joined, without the
   * pronunciation hints East Asian text may carry. Reads to the end of that element.
   */
  private static String text(XMLStreamReader xml, String element) throws XMLStreamException {
    StringBuilder text = new StringBuilder();
    int hints = 0;
    while (xml.hasNext()) {
      int event = xml.next();
      if (event == XMLStreamConstants.END_ELEMENT) {
        if (xml.getLocalName().equals(element)) {
          break;
        }
        if (xml.getLocalName().equals("rPh")) {
          hints--;
        }
      } else if (event == XMLStreamConstants.START_ELEMENT) {
        if (xml.getLocalName().equals("rPh")) {
          hints++;
        } else if (xml.getLocalName().equals("t")) {
          String piece = xml.getElementText();
          if (hints == 0) {
            text.append(piece);
          }
        }
      }
    }
    return text.toString();
  }

  /** {@code A} is 1, {@code Z} is 26, {@code AA} is 27. */
  private static int columnNumber(String letters) {
    int number = 0;
    for (char letter : letters.toUpperCase(Locale.ROOT).toCharArray()) {
      number = number * 26 + (letter - 'A' + 1);
    }
    return number;
  }

  /** A reader that takes the XML as it is written: no document types, nothing from outside. */
  private static XMLStreamReader reader(byte[] part) throws XMLStreamException {
    XMLInputFactory factory = XMLInputFactory.newFactory();
    factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
    factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
    return factory.createXMLStreamReader(new ByteArrayInputStream(part));
  }

  private static ApplicationException notPlain() {
    return SpreadsheetFiles.refused(
        "Spreadsheet cells must contain text or whole numbers, without formulas");
  }

  private static ApplicationException tooLarge() {
    return SpreadsheetFiles.refused("The spreadsheet exceeds import limits");
  }
}
