package uz.obo.platform.catalog.infrastructure;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import uz.obo.platform.common.error.ApplicationException;

/**
 * The parts of an XLSX workbook, which is a ZIP archive of XML files.
 *
 * <p>An uploaded archive is hostile until proven otherwise, so this reads it by hand and accepts
 * only the plainest kind: one disk, no encryption, stored or deflated parts, every size stated and
 * true, every checksum right, no part named twice, no bytes that belong to no part. Nothing is
 * unpacked beyond what its own table of contents promises, and that is bounded. Macros, embedded
 * objects and links to other files are refused by name; so is any XML that declares entities or
 * points outside the workbook.
 */
final class XlsxArchive {

  private static final int END_RECORD = 0x06054b50;
  private static final int DIRECTORY_ENTRY = 0x02014b50;
  private static final int LOCAL_HEADER = 0x04034b50;
  private static final int DATA_DESCRIPTOR = 0x08074b50;
  private static final int END_RECORD_LENGTH = 22;
  private static final int MAX_COMMENT_LENGTH = 65_535;

  private static final int MAX_PARTS = 256;
  private static final int MAX_PART_BYTES = 12 * 1024 * 1024;
  private static final int MAX_TOTAL_BYTES = 32 * 1024 * 1024;
  private static final int MAX_NAME_LENGTH = 240;

  /** No part may unpack to more than this many times its packed size. */
  private static final int MAX_RATIO = 200;

  private static final int ENCRYPTED = 1;
  private static final int SIZES_FOLLOW_THE_DATA = 8;
  private static final int STORED = 0;
  private static final int DEFLATED = 8;
  private static final int ZIP64_EXTRA = 0x0001;
  private static final int UNICODE_PATH_EXTRA = 0x7075;

  private static final Pattern UNSAFE_IN_A_NAME = Pattern.compile("[\\\\:\\u0000-\\u001f]");
  private static final Pattern ACTIVE_CONTENT =
      Pattern.compile("vba|externalLinks|embeddings|activeX|customUI", Pattern.CASE_INSENSITIVE);
  // Settings of the printer the workbook was last printed on: binary, harmless, never read here.
  private static final Pattern PRINTER_SETTINGS =
      Pattern.compile("xl/printerSettings/[^/]+\\.bin", Pattern.CASE_INSENSITIVE);
  private static final Pattern XML_NAME =
      Pattern.compile(".*\\.(?:xml|rels)", Pattern.CASE_INSENSITIVE);
  // A zero character is in no XML written as UTF-8, and in all of it written as UTF-16 or UTF-32,
  // where the words looked for here would not be found.
  private static final Pattern UNSAFE_XML =
      Pattern.compile(
          "\\u0000|<!DOCTYPE|<!ENTITY|TargetMode\\s*=\\s*[\"']External[\"']",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern WORKSHEET =
      Pattern.compile("xl/worksheets/[^/]+\\.xml", Pattern.CASE_INSENSITIVE);

  private final ByteBuffer bytes;
  private final int length;

  private XlsxArchive(byte[] file) {
    this.bytes = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
    this.length = file.length;
  }

  /** The unpacked parts of a workbook, by name. */
  record Parts(Map<String, byte[]> byName) {

    /** The one worksheet. */
    byte[] worksheet() {
      return byName.entrySet().stream()
          .filter(part -> WORKSHEET.matcher(part.getKey()).matches())
          .map(Map.Entry::getValue)
          .findFirst()
          .orElseThrow();
    }
  }

  /**
   * @throws ApplicationException {@code INVALID_IMPORT_FILE}
   */
  static Parts open(byte[] file) {
    Map<String, byte[]> parts;
    try {
      parts = new XlsxArchive(file).parts();
    } catch (IndexOutOfBoundsException | IllegalArgumentException truncated) {
      // The archive points outside itself.
      throw unsafe();
    }
    long worksheets = parts.keySet().stream().filter(n -> WORKSHEET.matcher(n).matches()).count();
    if (!parts.containsKey("[Content_Types].xml") || !parts.containsKey("xl/workbook.xml")) {
      throw unsafe();
    }
    if (worksheets != 1) {
      throw SpreadsheetFiles.refused("Use exactly one worksheet");
    }
    return new Parts(parts);
  }

  private Map<String, byte[]> parts() {
    int end = endRecord();
    // Split archives are for floppy disks.
    if (u16(end + 4) != 0 || u16(end + 6) != 0) {
      throw unsafe();
    }
    int count = u16(end + 10);
    long directorySize = u32(end + 12);
    long directoryStart = u32(end + 16);
    if (count > MAX_PARTS || count != u16(end + 8) || directoryStart + directorySize != end) {
      throw unsafe();
    }
    Map<String, byte[]> parts = new LinkedHashMap<>();
    List<long[]> ranges = new ArrayList<>();
    long total = 0;
    int cursor = (int) directoryStart;
    for (int entry = 0; entry < count; entry++) {
      if (cursor + 46 > end || bytes.getInt(cursor) != DIRECTORY_ENTRY) {
        throw unsafe();
      }
      int flags = u16(cursor + 8);
      int method = u16(cursor + 10);
      long crc = u32(cursor + 16);
      long packed = u32(cursor + 20);
      long unpacked = u32(cursor + 24);
      int nameLength = u16(cursor + 28);
      int extraLength = u16(cursor + 30);
      int commentLength = u16(cursor + 32);
      long offset = u32(cursor + 42);
      int next = cursor + 46 + nameLength + extraLength + commentLength;
      if ((flags & ENCRYPTED) != 0
          || u16(cursor + 34) != 0
          || (method != STORED && method != DEFLATED)
          || unpacked > MAX_PART_BYTES
          || unpacked > Math.max(256, packed) * MAX_RATIO
          || offset + 30 > directoryStart) {
        throw unsafe();
      }
      String name = name(cursor + 46, nameLength);
      if (parts.containsKey(name) || !isAcceptable(name)) {
        throw unsafe();
      }
      requirePlainExtras(cursor + 46 + nameLength, extraLength);
      total += unpacked;
      int local = (int) offset;
      if (total > MAX_TOTAL_BYTES
          || bytes.getInt(local) != LOCAL_HEADER
          || u16(local + 8) != method
          || u16(local + 6) != flags) {
        throw unsafe();
      }
      boolean sizesFollow = (flags & SIZES_FOLLOW_THE_DATA) != 0;
      if (!agrees(u32(local + 14), crc, sizesFollow)
          || !agrees(u32(local + 18), packed, sizesFollow)
          || !agrees(u32(local + 22), unpacked, sizesFollow)) {
        throw unsafe();
      }
      int localNameLength = u16(local + 26);
      int localExtraLength = u16(local + 28);
      long start = offset + 30 + localNameLength + localExtraLength;
      if (localNameLength != nameLength
          || !Arrays.equals(
              bytes.array(),
              local + 30,
              local + 30 + nameLength,
              bytes.array(),
              cursor + 46,
              cursor + 46 + nameLength)) {
        throw unsafe();
      }
      requirePlainExtras(local + 30 + localNameLength, localExtraLength);
      byte[] data = unpack((int) start, (int) packed, (int) unpacked, method);
      CRC32 checksum = new CRC32();
      checksum.update(data);
      if (checksum.getValue() != crc) {
        throw unsafe();
      }
      long partEnd = start + packed;
      if (sizesFollow) {
        partEnd = afterDescriptor(partEnd, directoryStart, crc, packed, unpacked);
      }
      ranges.add(new long[] {offset, partEnd});
      if (XML_NAME.matcher(name).matches() && UNSAFE_XML.matcher(utf8(data)).find()) {
        throw unsafe();
      }
      parts.put(name, data);
      cursor = next;
    }
    // Every byte before the table of contents belongs to exactly one part: none to two parts,
    // none to no part, and no part reaches into the table.
    ranges.sort(Comparator.comparingLong(range -> range[0]));
    long expected = 0;
    for (long[] range : ranges) {
      if (range[0] != expected) {
        throw unsafe();
      }
      expected = range[1];
    }
    if (expected != directoryStart || cursor != end) {
      throw unsafe();
    }
    return parts;
  }

  /** Where the record that ends the archive starts: the last one whose comment ends the file. */
  private int endRecord() {
    int earliest = Math.max(0, length - END_RECORD_LENGTH - MAX_COMMENT_LENGTH);
    for (int at = length - END_RECORD_LENGTH; at >= earliest; at--) {
      if (bytes.getInt(at) == END_RECORD && at + END_RECORD_LENGTH + u16(at + 20) == length) {
        return at;
      }
    }
    throw unsafe();
  }

  private String name(int at, int nameLength) {
    String name = utf8(Arrays.copyOfRange(bytes.array(), at, at + nameLength));
    boolean plain =
        !name.isEmpty()
            && name.length() <= MAX_NAME_LENGTH
            && !UNSAFE_IN_A_NAME.matcher(name).find()
            && !name.startsWith("/")
            && Arrays.stream(name.split("/", -1)).noneMatch(p -> p.equals("..") || p.equals("."));
    if (!plain) {
      throw unsafe();
    }
    return name;
  }

  private static boolean isAcceptable(String name) {
    if (PRINTER_SETTINGS.matcher(name).matches()) {
      return true;
    }
    return !ACTIVE_CONTENT.matcher(name).find() && !name.toLowerCase(Locale.ROOT).endsWith(".bin");
  }

  /** Extra fields must fill their space exactly and may not move sizes or names elsewhere. */
  private void requirePlainExtras(int from, int extraLength) {
    int at = from;
    int to = from + extraLength;
    while (at < to) {
      if (u16(at) == ZIP64_EXTRA || u16(at) == UNICODE_PATH_EXTRA) {
        throw unsafe();
      }
      at += 4 + u16(at + 2);
    }
    if (at != to) {
      throw unsafe();
    }
  }

  /**
   * What a part's own header says must be what the table of contents says. A part written without
   * knowing its sizes in advance may leave them zero there and state them after its data.
   */
  private static boolean agrees(long local, long directory, boolean sizesFollow) {
    return local == directory || sizesFollow && local == 0;
  }

  private byte[] unpack(int start, int packed, int unpacked, int method) {
    if (method == STORED) {
      if (packed != unpacked) {
        throw unsafe();
      }
      return Arrays.copyOfRange(bytes.array(), start, start + packed);
    }
    Inflater inflater = new Inflater(true);
    try {
      inflater.setInput(bytes.array(), start, packed);
      // One byte more than promised, to notice a part that keeps going.
      byte[] data = new byte[unpacked + 1];
      int filled = 0;
      while (!inflater.finished() && filled < data.length) {
        int read = inflater.inflate(data, filled, data.length - filled);
        if (read == 0 && (inflater.needsInput() || inflater.needsDictionary())) {
          break;
        }
        filled += read;
      }
      if (!inflater.finished() || filled != unpacked || inflater.getRemaining() != 0) {
        throw unsafe();
      }
      return Arrays.copyOf(data, unpacked);
    } catch (DataFormatException corrupt) {
      throw unsafe();
    } finally {
      inflater.end();
    }
  }

  private long afterDescriptor(long at, long directoryStart, long crc, long packed, long unpacked) {
    long position = at;
    if (position + 12 > directoryStart) {
      throw unsafe();
    }
    if (bytes.getInt((int) position) == DATA_DESCRIPTOR) {
      position += 4;
    }
    if (position + 12 > directoryStart
        || u32((int) position) != crc
        || u32((int) position + 4) != packed
        || u32((int) position + 8) != unpacked) {
      throw unsafe();
    }
    return position + 12;
  }

  private int u16(int at) {
    return Short.toUnsignedInt(bytes.getShort(at));
  }

  private long u32(int at) {
    return Integer.toUnsignedLong(bytes.getInt(at));
  }

  private static String utf8(byte[] data) {
    try {
      return StandardCharsets.UTF_8
          .newDecoder()
          .onMalformedInput(CodingErrorAction.REPORT)
          .onUnmappableCharacter(CodingErrorAction.REPORT)
          .decode(ByteBuffer.wrap(data))
          .toString();
    } catch (CharacterCodingException notUtf8) {
      throw unsafe();
    }
  }

  private static ApplicationException unsafe() {
    return SpreadsheetFiles.refused("The spreadsheet archive is unsupported or unsafe");
  }
}
