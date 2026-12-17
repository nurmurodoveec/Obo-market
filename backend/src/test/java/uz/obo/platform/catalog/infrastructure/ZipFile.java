package uz.obo.platform.catalog.infrastructure;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/**
 * A ZIP archive written by hand, so that a test can say where every field of it is and then lie in
 * exactly one of them.
 */
final class ZipFile {

  static final int STORED = 0;
  static final int DEFLATED = 8;

  /** Where the parts' own headers start, in the order they were added. */
  final List<Integer> locals = new ArrayList<>();

  /** Where the parts' entries in the table of contents start. */
  final List<Integer> entries = new ArrayList<>();

  /** Where the checksum and sizes written after a part's data start, for each such part. */
  final List<Integer> descriptors = new ArrayList<>();

  /** Where the record that ends the archive starts. */
  int end;

  /** Whether what is written after a part's data starts with the mark that is optional there. */
  boolean signDescriptors = true;

  private final List<byte[]> extras = new ArrayList<>();

  private final List<byte[]> names = new ArrayList<>();
  private final List<int[]> facts = new ArrayList<>();
  private final ByteArrayOutputStream file = new ByteArrayOutputStream();
  private byte[] bytes;

  /** Adds a part with its sizes in its own header. */
  ZipFile add(String name, byte[] data, int method) {
    return add(name, data, method, false, new byte[0]);
  }

  /**
   * @param sizesFollow whether the part's header leaves its sizes zero and states them after its
   *     data, as a program does that writes without looking back
   * @param extra an extra field for both of the part's headers
   */
  ZipFile add(String name, byte[] data, int method, boolean sizesFollow, byte[] extra) {
    byte[] encoded = name.getBytes(StandardCharsets.UTF_8);
    byte[] packed = method == DEFLATED ? deflate(data) : data;
    CRC32 crc = new CRC32();
    crc.update(data);
    int flags = sizesFollow ? 8 : 0;
    locals.add(file.size());
    ByteBuffer header = buffer(30);
    header.putInt(0x04034b50).putShort((short) 20).putShort((short) flags).putShort((short) method);
    header.putInt(0);
    header.putInt(sizesFollow ? 0 : (int) crc.getValue());
    header.putInt(sizesFollow ? 0 : packed.length);
    header.putInt(sizesFollow ? 0 : data.length);
    header.putShort((short) encoded.length).putShort((short) extra.length);
    file.writeBytes(header.array());
    file.writeBytes(encoded);
    file.writeBytes(extra);
    file.writeBytes(packed);
    if (sizesFollow) {
      descriptors.add(file.size() + (signDescriptors ? 4 : 0));
      ByteBuffer after = buffer(signDescriptors ? 16 : 12);
      if (signDescriptors) {
        after.putInt(0x08074b50);
      }
      after.putInt((int) crc.getValue()).putInt(packed.length).putInt(data.length);
      file.writeBytes(after.array());
    }
    names.add(encoded);
    facts.add(
        new int[] {
          flags,
          method,
          (int) crc.getValue(),
          packed.length,
          data.length,
          locals.getLast(),
          extra.length
        });
    extras.add(extra);
    return this;
  }

  /**
   * Adds a part exactly as described, true or not: these packed bytes, said to be packed this way
   * and to unpack to this size with this checksum.
   */
  ZipFile addAsDescribed(String name, byte[] packed, int method, long crc, int unpackedSize) {
    byte[] encoded = name.getBytes(StandardCharsets.UTF_8);
    locals.add(file.size());
    ByteBuffer header = buffer(30);
    header.putInt(0x04034b50).putShort((short) 20).putShort((short) 0).putShort((short) method);
    header.putInt(0).putInt((int) crc).putInt(packed.length).putInt(unpackedSize);
    header.putShort((short) encoded.length).putShort((short) 0);
    file.writeBytes(header.array());
    file.writeBytes(encoded);
    file.writeBytes(packed);
    names.add(encoded);
    facts.add(new int[] {0, method, (int) crc, packed.length, unpackedSize, locals.getLast(), 0});
    extras.add(new byte[0]);
    return this;
  }

  /** Bytes inside the table of contents that belong to no entry, after the last one. */
  ZipFile strayInTheTable(byte[] nothing) {
    strayInTable = nothing;
    return this;
  }

  private byte[] strayInTable = new byte[0];

  /** Bytes that belong to no part, where the next part or the table of contents would start. */
  ZipFile stray(byte[] nothing) {
    file.writeBytes(nothing);
    return this;
  }

  /** The finished archive; from now on its fields can be read and changed. */
  ZipFile close() {
    int directory = file.size();
    for (int part = 0; part < names.size(); part++) {
      int[] fact = facts.get(part);
      entries.add(file.size());
      ByteBuffer entry = buffer(46);
      entry.putInt(0x02014b50).putShort((short) 20).putShort((short) 20);
      entry.putShort((short) fact[0]).putShort((short) fact[1]).putInt(0);
      entry.putInt(fact[2]).putInt(fact[3]).putInt(fact[4]);
      entry.putShort((short) names.get(part).length).putShort((short) fact[6]).putShort((short) 0);
      entry.putShort((short) 0).putShort((short) 0).putInt(0).putInt(fact[5]);
      file.writeBytes(entry.array());
      file.writeBytes(names.get(part));
      file.writeBytes(extras.get(part));
    }
    file.writeBytes(strayInTable);
    end = file.size();
    ByteBuffer last = buffer(22);
    last.putInt(0x06054b50).putShort((short) 0).putShort((short) 0);
    last.putShort((short) names.size()).putShort((short) names.size());
    last.putInt(end - directory).putInt(directory).putShort((short) 0);
    file.writeBytes(last.array());
    bytes = file.toByteArray();
    return this;
  }

  byte[] bytes() {
    return bytes.clone();
  }

  /** The archive with the two bytes at {@code at} replaced. */
  byte[] withShort(int at, int value) {
    byte[] changed = bytes();
    ByteBuffer.wrap(changed).order(ByteOrder.LITTLE_ENDIAN).putShort(at, (short) value);
    return changed;
  }

  /** The archive with the four bytes at {@code at} replaced. */
  byte[] withInt(int at, long value) {
    byte[] changed = bytes();
    ByteBuffer.wrap(changed).order(ByteOrder.LITTLE_ENDIAN).putInt(at, (int) value);
    return changed;
  }

  int intAt(int at) {
    return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(at);
  }

  private static ByteBuffer buffer(int size) {
    return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
  }

  static byte[] deflate(byte[] data) {
    Deflater deflater = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
    deflater.setInput(data);
    deflater.finish();
    ByteArrayOutputStream packed = new ByteArrayOutputStream();
    byte[] chunk = new byte[8192];
    while (!deflater.finished()) {
      packed.write(chunk, 0, deflater.deflate(chunk));
    }
    deflater.end();
    return packed.toByteArray();
  }
}
