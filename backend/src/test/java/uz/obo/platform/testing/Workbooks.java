package uz.obo.platform.testing;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Makes XLSX workbooks for tests: the smallest set of parts a spreadsheet program would still open,
 * packed by the JDK's own ZIP writer.
 */
public final class Workbooks {

  public static final String SHEET = "xl/worksheets/sheet1.xml";
  public static final String SHARED_STRINGS = "xl/sharedStrings.xml";
  public static final String STYLES = "xl/styles.xml";

  private static final String MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
  private static final String RELATIONSHIPS =
      "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
  private static final String PACKAGE =
      "http://schemas.openxmlformats.org/package/2006/relationships";
  private static final String HEAD =
      "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>";

  private Workbooks() {}

  /**
   * A workbook with one sheet holding these rows from its first row down.
   *
   * @param rows a {@link String} cell is text, a {@link Number} cell a number, {@code null} no cell
   */
  public static byte[] xlsx(List<List<Object>> rows) {
    return zip(parts(rows));
  }

  /** The same workbook as it travels inside a JSON body. */
  public static String base64(byte[] file) {
    return Base64.getEncoder().encodeToString(file);
  }

  /** The parts of {@link #xlsx}, by name, for a test to change before packing them. */
  public static Map<String, byte[]> parts(List<List<Object>> rows) {
    List<String> strings = new ArrayList<>();
    StringBuilder data = new StringBuilder();
    for (int row = 0; row < rows.size(); row++) {
      data.append("<row r=\"").append(row + 1).append("\">");
      for (int column = 0; column < rows.get(row).size(); column++) {
        Object value = rows.get(row).get(column);
        String at = columnName(column) + (row + 1);
        if (value instanceof Number number) {
          data.append("<c r=\"").append(at).append("\"><v>").append(number).append("</v></c>");
        } else if (value != null) {
          int index = strings.indexOf(value.toString());
          if (index < 0) {
            strings.add(value.toString());
            index = strings.size() - 1;
          }
          data.append("<c r=\"")
              .append(at)
              .append("\" t=\"s\"><v>")
              .append(index)
              .append("</v></c>");
        }
      }
      data.append("</row>");
    }
    StringBuilder shared = new StringBuilder();
    strings.forEach(text ->
        shared.append("<si><t xml:space=\"preserve\">").append(escape(text)).append("</t></si>"));
    return partsOf(
        sheet(data.toString()),
        HEAD + "<sst xmlns=\"" + MAIN + "\" count=\"" + strings.size() + "\">" + shared + "</sst>");
  }

  /** A workbook whose sheet holds exactly this XML between its {@code sheetData} tags. */
  public static Map<String, byte[]> partsOf(String sheet, String sharedStrings) {
    Map<String, byte[]> parts = new LinkedHashMap<>();
    put(
        parts,
        "[Content_Types].xml",
        HEAD
            + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
            + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package"
            + ".relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/>"
            + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxml"
            + "formats-officedocument.spreadsheetml.sheet.main+xml\"/></Types>");
    put(
        parts,
        "_rels/.rels",
        HEAD
            + "<Relationships xmlns=\""
            + PACKAGE
            + "\"><Relationship Id=\"rId1\" Type=\""
            + RELATIONSHIPS
            + "/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>");
    put(
        parts,
        "xl/workbook.xml",
        HEAD
            + "<workbook xmlns=\""
            + MAIN
            + "\" xmlns:r=\""
            + RELATIONSHIPS
            + "\"><sheets><sheet name=\"Products\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
    put(
        parts,
        "xl/_rels/workbook.xml.rels",
        HEAD
            + "<Relationships xmlns=\""
            + PACKAGE
            + "\"><Relationship Id=\"rId1\" Type=\""
            + RELATIONSHIPS
            + "/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>");
    put(parts, SHEET, sheet);
    if (sharedStrings != null) {
      put(parts, SHARED_STRINGS, sharedStrings);
    }
    return parts;
  }

  /** A whole sheet part around what goes between its {@code sheetData} tags. */
  public static String sheet(String data) {
    return HEAD
        + "<worksheet xmlns=\""
        + MAIN
        + "\"><sheetData>"
        + data
        + "</sheetData></worksheet>";
  }

  /** A styles part whose cell styles use these number formats, by id, with these custom ones. */
  public static String styles(Map<Integer, String> customFormats, int... cellStyleFormats) {
    StringBuilder formats = new StringBuilder();
    customFormats.forEach((id, code) ->
        formats
            .append("<numFmt numFmtId=\"")
            .append(id)
            .append("\" formatCode=\"")
            .append(escape(code))
            .append("\"/>"));
    StringBuilder styles = new StringBuilder();
    for (int format : cellStyleFormats) {
      styles.append("<xf numFmtId=\"").append(format).append("\" fontId=\"0\"/>");
    }
    return HEAD
        + "<styleSheet xmlns=\""
        + MAIN
        + "\"><numFmts>"
        + formats
        + "</numFmts><cellStyleXfs><xf numFmtId=\"14\"/></cellStyleXfs><cellXfs>"
        + styles
        + "</cellXfs></styleSheet>";
  }

  public static void put(Map<String, byte[]> parts, String name, String xml) {
    parts.put(name, xml.getBytes(StandardCharsets.UTF_8));
  }

  /** Packs the parts the way the JDK does: deflated, each part's sizes written after its data. */
  public static byte[] zip(Map<String, byte[]> parts) {
    ByteArrayOutputStream file = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(file)) {
      for (Map.Entry<String, byte[]> part : parts.entrySet()) {
        zip.putNextEntry(new ZipEntry(part.getKey()));
        zip.write(part.getValue());
        zip.closeEntry();
      }
    } catch (IOException impossible) {
      throw new UncheckedIOException(impossible);
    }
    return file.toByteArray();
  }

  private static String columnName(int column) {
    return column < 26
        ? String.valueOf((char) ('A' + column))
        : columnName(column / 26 - 1) + (char) ('A' + column % 26);
  }

  private static String escape(String text) {
    return text.replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;");
  }
}
