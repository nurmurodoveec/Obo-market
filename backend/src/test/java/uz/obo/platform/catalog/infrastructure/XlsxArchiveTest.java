package uz.obo.platform.catalog.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static uz.obo.platform.catalog.infrastructure.ZipFile.DEFLATED;
import static uz.obo.platform.catalog.infrastructure.ZipFile.STORED;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import uz.obo.platform.catalog.infrastructure.XlsxArchive.Parts;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.testing.Workbooks;

class XlsxArchiveTest {

  private static final String UNSAFE = "The spreadsheet archive is unsupported or unsafe";
  private static final String ONE_SHEET = "Use exactly one worksheet";
  private static final String TYPES = "[Content_Types].xml";
  private static final String WORKBOOK = "xl/workbook.xml";
  private static final String SHEET = "xl/worksheets/sheet1.xml";
  private static final byte[] XML =
      "<a xmlns=\"urn:x\"><b>text</b></a>".getBytes(StandardCharsets.UTF_8);
  private static final byte[] SHEET_XML =
      Workbooks.sheet("<row r=\"1\"><c r=\"A1\"><v>60</v></c></row>")
          .getBytes(StandardCharsets.UTF_8);

  /** The three parts every workbook has: two stored, the sheet deflated. */
  private static ZipFile workbook() {
    return new ZipFile()
        .add(TYPES, XML, STORED)
        .add(WORKBOOK, XML, STORED)
        .add(SHEET, SHEET_XML, DEFLATED);
  }

  private static ZipFile workbookWith(String name, byte[] data, int method) {
    return workbook().add(name, data, method).close();
  }

  private static void assertRefused(byte[] file, String why) {
    assertThatThrownBy(() -> XlsxArchive.open(file))
        .isInstanceOfSatisfying(
            ApplicationException.class,
            refused -> {
              assertThat(refused.code()).isEqualTo(ErrorCode.INVALID_IMPORT_FILE);
              assertThat(refused.getMessage()).isEqualTo(why);
            });
  }

  private static void assertUnsafe(byte[] file) {
    assertRefused(file, UNSAFE);
  }

  private static long crc(byte[] data) {
    java.util.zip.CRC32 crc = new java.util.zip.CRC32();
    crc.update(data);
    return crc.getValue();
  }

  private static byte[] noise(int size) {
    byte[] noise = new byte[size];
    new Random(7).nextBytes(noise);
    return noise;
  }

  @Nested
  class APlainWorkbook {

    @Test
    void isOpenedIntoItsPartsByName() {
      Parts parts = XlsxArchive.open(workbook().close().bytes());

      assertThat(parts.byName().keySet()).containsExactly(TYPES, WORKBOOK, SHEET);
      assertThat(parts.byName().get(TYPES)).isEqualTo(XML);
      assertThat(parts.byName().get(SHEET)).isEqualTo(SHEET_XML);
      assertThat(parts.worksheet()).isEqualTo(SHEET_XML);
    }

    @Test
    void mayStateItsSizesAfterEachPartWithOrWithoutTheMarkThatIsOptionalThere() {
      for (boolean signed : List.of(true, false)) {
        ZipFile zip = new ZipFile();
        zip.signDescriptors = signed;
        zip.add(TYPES, XML, DEFLATED, true, new byte[0])
            .add(WORKBOOK, XML, STORED, true, new byte[0])
            .add(SHEET, SHEET_XML, DEFLATED, true, new byte[0])
            .close();

        assertThat(XlsxArchive.open(zip.bytes()).worksheet()).isEqualTo(SHEET_XML);
        // what is stated there must be true
        for (int field = 0; field < 3; field++) {
          int at = zip.descriptors.get(2) + field * 4;
          assertUnsafe(zip.withInt(at, zip.intAt(at) + 1));
        }
      }
    }

    @Test
    void isOpenedAsTheJdkPacksIt() {
      Map<String, byte[]> written =
          Workbooks.parts(List.of(List.of("sku", "pieces_per_box"), List.of("WF-1", 60)));

      Parts parts = XlsxArchive.open(Workbooks.zip(written));

      assertThat(parts.byName().keySet()).containsExactlyElementsOf(written.keySet());
      written.forEach((name, data) -> assertThat(parts.byName().get(name)).isEqualTo(data));
    }

    @Test
    void mayEndWithAComment() {
      ZipFile zip = workbook().close();
      byte[] comment = "exported for the shop".getBytes(StandardCharsets.UTF_8);
      byte[] commented =
          Arrays.copyOf(
              zip.withShort(zip.end + 20, comment.length), zip.bytes().length + comment.length);
      System.arraycopy(comment, 0, commented, zip.bytes().length, comment.length);

      assertThat(XlsxArchive.open(commented).worksheet()).isEqualTo(SHEET_XML);
      // a comment that is not all there, or more than was announced, is not the end of an archive
      assertUnsafe(Arrays.copyOf(commented, commented.length - 1));
      assertUnsafe(Arrays.copyOf(commented, commented.length + 1));
    }

    @Test
    void mayCarryPicturesThemesAndPrinterSettings() {
      ZipFile zip =
          workbook()
              .add("xl/media/image1.png", noise(300), STORED)
              .add("xl/theme/theme1.xml", XML, DEFLATED)
              .add("xl/printerSettings/printerSettings1.bin", noise(120), DEFLATED)
              .add("docProps/app.xml", XML, DEFLATED)
              .close();

      assertThat(XlsxArchive.open(zip.bytes()).byName()).hasSize(7);
    }

    @Test
    void mayCarryExtraFieldsThatMoveNothing() {
      byte[] timestamp = {0x55, 0x54, 5, 0, 1, 0, 0, 0, 0};
      ZipFile zip =
          new ZipFile()
              .add(TYPES, XML, STORED, false, timestamp)
              .add(WORKBOOK, XML, DEFLATED, true, timestamp)
              .add(SHEET, SHEET_XML, DEFLATED)
              .close();

      assertThat(XlsxArchive.open(zip.bytes()).byName()).hasSize(3);
    }
  }

  @Nested
  class WhatIsNotAWorkbook {

    @Test
    void anythingThatIsNotAnArchive() {
      assertUnsafe(new byte[0]);
      assertUnsafe(new byte[21]);
      assertUnsafe(new byte[22]);
      assertUnsafe(noise(4096));
      assertUnsafe("sku,name\nWF-1,Vafli\n".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void anArchiveWithoutTheTwoPartsEveryWorkbookHas() {
      assertUnsafe(
          new ZipFile().add(WORKBOOK, XML, STORED).add(SHEET, SHEET_XML, STORED).close().bytes());
      assertUnsafe(
          new ZipFile().add(TYPES, XML, STORED).add(SHEET, SHEET_XML, STORED).close().bytes());
    }

    @Test
    void aWorkbookWithNoSheetOrWithSeveral() {
      assertRefused(
          new ZipFile().add(TYPES, XML, STORED).add(WORKBOOK, XML, STORED).close().bytes(),
          ONE_SHEET);
      assertRefused(workbookWith("xl/worksheets/sheet2.xml", SHEET_XML, STORED).bytes(), ONE_SHEET);
      assertRefused(workbookWith("XL/Worksheets/Sheet2.XML", SHEET_XML, STORED).bytes(), ONE_SHEET);
      // what lies deeper is not a sheet
      assertThat(
              XlsxArchive.open(
                      workbookWith("xl/worksheets/_rels/sheet1.xml.rels", XML, STORED).bytes())
                  .worksheet())
          .isEqualTo(SHEET_XML);
    }

    @Test
    void aWorkbookThatCarriesProgramsOrPointsToOtherFiles() {
      for (String name :
          List.of(
              "xl/vbaProject.bin",
              "xl/VBAPROJECT.xml",
              "xl/externalLinks/externalLink1.xml",
              "xl/embeddings/oleObject1.xml",
              "xl/activeX/activeX1.xml",
              "customUI/customUI.xml",
              "xl/media/payload.bin",
              "xl/printerSettings/deeper/printerSettings1.bin",
              "printerSettings/printerSettings1.bin")) {
        assertThatThrownBy(() -> XlsxArchive.open(workbookWith(name, XML, STORED).bytes()))
            .as(name)
            .isInstanceOf(ApplicationException.class)
            .hasMessage(UNSAFE);
      }
    }

    @Test
    void xmlThatDeclaresEntitiesOrPointsOutsideTheWorkbook() {
      for (String xml :
          List.of(
              "<!DOCTYPE a [<!ENTITY x \"y\">]><a>&x;</a>",
              "<!doctype a><a/>",
              "<a><!ENTITY x SYSTEM \"file:///etc/passwd\"></a>",
              "<Relationships><Relationship Target=\"http://x\" TargetMode=\"External\"/></Relationships>",
              "<Relationships><Relationship TargetMode = 'external' Target=\"\\\\host\\share\"/></Relationships>")) {
        byte[] data = xml.getBytes(StandardCharsets.UTF_8);
        assertUnsafe(workbookWith("xl/styles.xml", data, DEFLATED).bytes());
        assertUnsafe(workbookWith("xl/worksheets/_rels/sheet1.xml.RELS", data, STORED).bytes());
        // the same bytes in a picture are a picture's business
        assertThat(
                XlsxArchive.open(workbookWith("xl/media/image1.png", data, STORED).bytes())
                    .byName())
            .hasSize(4);
      }
      assertUnsafe(
          workbookWith("xl/styles.xml", new byte[] {'<', 'a', '>', (byte) 0xff}, STORED).bytes());
      // written in another encoding, where those words would not be found
      for (java.nio.charset.Charset other :
          List.of(StandardCharsets.UTF_16LE, StandardCharsets.UTF_16BE, StandardCharsets.UTF_16)) {
        assertUnsafe(workbookWith("xl/styles.xml", "<a>b</a>".getBytes(other), STORED).bytes());
        assertUnsafe(
            workbookWith("xl/styles.xml", "<!DOCTYPE a><a>b</a>".getBytes(other), DEFLATED)
                .bytes());
      }
    }
  }

  @Nested
  class AnArchiveThatIsNotPlain {

    @Test
    void namesThatLeaveTheArchiveOrCannotBeRead() {
      for (String name :
          List.of(
              "/xl/styles.xml",
              "../styles.xml",
              "xl/../styles.xml",
              "xl/./styles.xml",
              "xl/..",
              "xl\\styles.xml",
              "c:styles.xml",
              "xl/sty\u0001les.xml",
              "xl/" + "s".repeat(238))) {
        assertThatThrownBy(() -> XlsxArchive.open(workbookWith(name, XML, STORED).bytes()))
            .as(name)
            .hasMessage(UNSAFE);
      }
      assertThat(
              XlsxArchive.open(workbookWith("xl/" + "s".repeat(237), XML, STORED).bytes()).byName())
          .hasSize(4);
      assertThat(XlsxArchive.open(workbookWith("xl/стили..xml", XML, STORED).bytes()).byName())
          .containsKey("xl/стили..xml");

      ZipFile zip = workbookWith("xl/styles.xml", XML, STORED);
      byte[] unreadable = zip.bytes();
      unreadable[zip.locals.get(3) + 30] = (byte) 0xff;
      unreadable[zip.entries.get(3) + 46] = (byte) 0xff;
      assertUnsafe(unreadable);

      ZipFile nameless = workbookWith("", XML, STORED);
      assertUnsafe(nameless.bytes());
    }

    @Test
    void aPartNamedTwiceOrTwoNamesForOnePart() {
      assertUnsafe(workbookWith(WORKBOOK, XML, STORED).bytes());

      ZipFile zip = workbookWith("xl/styles.xml", XML, STORED);
      assertUnsafe(zip.withInt(zip.entries.get(3) + 42, zip.locals.get(1)));
    }

    @Test
    void aNameThatDiffersBetweenAPartAndTheTableOfContents() {
      ZipFile zip = workbookWith("xl/styles.xml", XML, STORED);
      byte[] renamed = zip.bytes();
      renamed[zip.locals.get(3) + 30 + 3] = 'S';

      assertUnsafe(renamed);
      assertUnsafe(zip.withShort(zip.locals.get(3) + 26, 12));
    }

    @Test
    void encryptionOtherWaysOfPackingAndSeveralDisks() {
      ZipFile zip = workbook().close();
      int entry = zip.entries.get(2);
      int local = zip.locals.get(2);

      byte[] encrypted = zip.withShort(entry + 8, 1);
      encrypted[local + 6] = 1;
      assertUnsafe(encrypted);
      for (int method : List.of(1, 9, 12, 14, 93, 99)) {
        byte[] packedOtherwise = zip.withShort(entry + 10, method);
        packedOtherwise[local + 8] = (byte) method;
        assertUnsafe(packedOtherwise);
      }
      // a part and the table of contents must agree on both
      assertUnsafe(zip.withShort(entry + 8, 8));
      assertUnsafe(zip.withShort(local + 6, 0x800));
      assertUnsafe(zip.withShort(entry + 10, STORED));
      assertUnsafe(zip.withShort(local + 8, STORED));
      assertUnsafe(zip.withShort(entry + 34, 1));
      assertUnsafe(zip.withShort(zip.end + 4, 1));
      assertUnsafe(zip.withShort(zip.end + 6, 1));
    }

    @Test
    void aTableOfContentsThatIsNotWhereOrWhatItIsSaidToBe() {
      ZipFile zip = workbook().close();

      assertUnsafe(zip.withShort(zip.end + 8, 2));
      assertUnsafe(zip.withShort(zip.end + 10, 2));
      assertUnsafe(zip.withShort(zip.end + 10, 4));
      assertUnsafe(zip.withInt(zip.end + 12, zip.intAt(zip.end + 12) - 1));
      assertUnsafe(zip.withInt(zip.end + 16, zip.intAt(zip.end + 16) + 1));
      assertUnsafe(zip.withInt(zip.end + 16, 0xffff_ffffL));
      assertUnsafe(zip.withInt(zip.entries.get(1), 0x02014b51));
      assertUnsafe(zip.withInt(zip.locals.get(1), 0x04034b51));
      assertUnsafe(zip.withInt(zip.entries.get(2) + 42, zip.locals.get(2) + 1));
      // the comment of an entry would have to be inside the table
      assertUnsafe(zip.withShort(zip.entries.get(2) + 32, 1));
      assertUnsafe(new ZipFile().close().bytes());
    }

    @Test
    void moreThanTwoHundredAndFiftySixParts() {
      ZipFile most = workbook();
      for (int part = 0; part < 253; part++) {
        most.add("xl/media/image" + part + ".png", new byte[] {1}, STORED);
      }
      assertThat(XlsxArchive.open(most.close().bytes()).byName()).hasSize(256);

      ZipFile tooMany = workbook();
      for (int part = 0; part < 254; part++) {
        tooMany.add("xl/media/image" + part + ".png", new byte[] {1}, STORED);
      }
      assertUnsafe(tooMany.close().bytes());
    }

    @Test
    void sizesAndChecksumsThatAreNotTrue() {
      ZipFile zip = workbook().close();
      for (int part : List.of(0, 2)) {
        int entry = zip.entries.get(part);
        int local = zip.locals.get(part);
        for (int field : List.of(16, 20, 24)) {
          // the table of contents lies
          assertUnsafe(zip.withInt(entry + field, zip.intAt(entry + field) + 1));
          // both lie alike
          byte[] both = zip.withInt(entry + field, zip.intAt(entry + field) + 1);
          both[local + field - 2] = (byte) (both[local + field - 2] + 1);
          assertUnsafe(both);
        }
        for (int field : List.of(14, 18, 22)) {
          // the part's own header lies
          assertUnsafe(zip.withInt(local + field, zip.intAt(local + field) + 1));
          // and may leave them out only when it states them after its data
          assertUnsafe(zip.withInt(local + field, 0));
        }
      }
      byte[] damaged = zip.bytes();
      damaged[zip.locals.get(0) + 30 + TYPES.length() + 5] ^= 0x20;
      assertUnsafe(damaged);
      byte[] damagedPacked = zip.bytes();
      damagedPacked[zip.entries.get(0) - 3] ^= 0x55;
      assertUnsafe(damagedPacked);
    }

    @Test
    void aPartThatUnpacksToMoreOrLessThanItSays() {
      byte[] data = "<a>".concat("b".repeat(3000)).concat("</a>").getBytes(StandardCharsets.UTF_8);
      for (int lie : List.of(-1, 1, -3000, 3000)) {
        ZipFile zip = workbookWith("xl/styles.xml", data, DEFLATED);
        byte[] lying = zip.withInt(zip.entries.get(3) + 24, data.length + lie);
        System.arraycopy(
            zip.withInt(zip.locals.get(3) + 22, data.length + lie),
            zip.locals.get(3),
            lying,
            zip.locals.get(3),
            30);
        assertUnsafe(lying);
      }
    }

    @Test
    void packedBytesThatGoOnAfterThePartHasEnded() {
      byte[] data = "<a>".concat("b".repeat(3000)).concat("</a>").getBytes(StandardCharsets.UTF_8);
      ZipFile zip = workbookWith("xl/styles.xml", data, DEFLATED);
      int entry = zip.entries.get(3);
      int local = zip.locals.get(3);
      int packed = zip.intAt(entry + 20);
      // the same archive with four more bytes counted as the part's packed data
      byte[] whole = zip.bytes();
      int dataEnd = local + 30 + "xl/styles.xml".length() + packed;
      byte[] longer = new byte[whole.length + 4];
      System.arraycopy(whole, 0, longer, 0, dataEnd);
      System.arraycopy(whole, dataEnd, longer, dataEnd + 4, whole.length - dataEnd);
      java.nio.ByteBuffer fields =
          java.nio.ByteBuffer.wrap(longer).order(java.nio.ByteOrder.LITTLE_ENDIAN);
      fields.putInt(local + 18, packed + 4);
      fields.putInt(entry + 4 + 20, packed + 4);
      fields.putInt(zip.end + 4 + 16, zip.intAt(zip.end + 16) + 4);

      assertUnsafe(longer);
    }

    @Test
    void aPartWhoseOwnHeaderNamesItDifferentlyThroughALongerName() {
      // four bytes after the name: an extra field to one reader, part of the name to another
      byte[] harmless = {'.', 'b', 'a', 'k'};
      ZipFile zip = workbook().add("xl/styles.xml", XML, STORED, false, new byte[0]).close();
      assertThat(XlsxArchive.open(zip.bytes()).byName()).hasSize(4);

      ZipFile twoFaced = new ZipFile().add(TYPES, XML, STORED).add(WORKBOOK, XML, STORED);
      twoFaced.add(SHEET, SHEET_XML, STORED);
      twoFaced.addAsDescribed("xl/styles.xml.bak", XML, STORED, crc(XML), XML.length).close();
      // the table of contents calls the same part by the shorter name
      byte[] bytes = twoFaced.bytes();
      int entry = twoFaced.entries.get(3);
      byte[] shorter = new byte[bytes.length - harmless.length];
      System.arraycopy(bytes, 0, shorter, 0, entry + 46 + "xl/styles.xml".length());
      System.arraycopy(
          bytes,
          entry + 46 + "xl/styles.xml.bak".length(),
          shorter,
          entry + 46 + "xl/styles.xml".length(),
          bytes.length - (entry + 46 + "xl/styles.xml.bak".length()));
      ByteBuffer fields = ByteBuffer.wrap(shorter).order(ByteOrder.LITTLE_ENDIAN);
      fields.putShort(entry + 28, (short) "xl/styles.xml".length());
      int end = twoFaced.end - harmless.length;
      fields.putInt(end + 12, fields.getInt(end + 12) - harmless.length);

      assertUnsafe(shorter);
    }

    @Test
    void aTableOfContentsWithBytesThatAreNoEntry() {
      assertUnsafe(workbook().strayInTheTable(new byte[] {0}).close().bytes());
      assertUnsafe(workbook().strayInTheTable(new byte[46]).close().bytes());
    }

    @Test
    void aPartWhoseChecksumWasMadeToFitASizeItDoesNotHave() {
      byte[] real = "a picture".getBytes(StandardCharsets.UTF_8);
      byte[] padded = Arrays.copyOf(real, real.length + 3);
      ZipFile honest =
          workbook()
              .addAsDescribed(
                  "xl/media/image1.png", ZipFile.deflate(real), DEFLATED, crc(real), real.length);
      assertThat(XlsxArchive.open(honest.close().bytes()).byName().get("xl/media/image1.png"))
          .isEqualTo(real);

      // says three bytes more, with the checksum those bytes would give as zeros
      assertUnsafe(
          workbook()
              .addAsDescribed(
                  "xl/media/image1.png",
                  ZipFile.deflate(real),
                  DEFLATED,
                  crc(padded),
                  padded.length)
              .close()
              .bytes());
    }

    @Test
    void packedDataThatStopsBeforeItSaysItIsFinished() {
      byte[] real = "<a>text</a>".getBytes(StandardCharsets.UTF_8);
      // one block of plain bytes that announces another block, which never comes
      ByteBuffer block = ByteBuffer.allocate(5 + real.length).order(ByteOrder.LITTLE_ENDIAN);
      block.put((byte) 0).putShort((short) real.length).putShort((short) ~real.length).put(real);
      byte[] lastBlock = block.array().clone();
      lastBlock[0] = 1;

      assertThat(
              XlsxArchive.open(
                      workbook()
                          .addAsDescribed(
                              "xl/styles.xml", lastBlock, DEFLATED, crc(real), real.length)
                          .close()
                          .bytes())
                  .byName()
                  .get("xl/styles.xml"))
          .isEqualTo(real);
      assertUnsafe(
          workbook()
              .addAsDescribed("xl/styles.xml", block.array(), DEFLATED, crc(real), real.length)
              .close()
              .bytes());
    }

    @Test
    void bytesThatBelongToNoPart() {
      assertUnsafe(workbook().stray(new byte[] {0}).close().bytes());
      assertUnsafe(
          new ZipFile()
              .stray(new byte[4])
              .add(TYPES, XML, STORED)
              .add(WORKBOOK, XML, STORED)
              .add(SHEET, SHEET_XML, STORED)
              .close()
              .bytes());
      assertUnsafe(
          new ZipFile()
              .add(TYPES, XML, STORED)
              .stray(noise(64))
              .add(WORKBOOK, XML, STORED)
              .add(SHEET, SHEET_XML, STORED)
              .close()
              .bytes());
    }

    @Test
    void extraFieldsThatMoveSizesOrNamesElsewhereOrDoNotFillTheirSpace() {
      byte[] zip64 = {1, 0, 4, 0, 0, 0, 0, 0};
      byte[] unicodePath = {0x75, 0x70, 2, 0, 1, 0};
      byte[] overrunning = {0x55, 0x54, 9, 0, 1};
      byte[] tooShort = {0x55, 0x54, 0};
      for (byte[] extra : List.of(zip64, unicodePath, overrunning, tooShort)) {
        assertUnsafe(workbook().add("xl/styles.xml", XML, STORED, false, extra).close().bytes());
      }
      // in the part's own header alone
      byte[] harmless = {0x55, 0x54, 4, 0, 0, 0, 0, 0};
      ZipFile zip = workbook().add("xl/styles.xml", XML, STORED, false, harmless).close();
      assertThat(XlsxArchive.open(zip.bytes()).byName()).hasSize(4);
      int localExtra = zip.locals.get(3) + 30 + "xl/styles.xml".length();
      assertUnsafe(zip.withShort(localExtra, 1));
      assertUnsafe(zip.withShort(localExtra + 2, 5));
      int entryExtra = zip.entries.get(3) + 46 + "xl/styles.xml".length();
      assertUnsafe(zip.withShort(entryExtra, 0x7075));
      assertUnsafe(zip.withShort(entryExtra + 2, 3));
    }
  }

  @Nested
  class AnArchiveMadeToExhaustTheServer {

    @Test
    void aPartLargerThanTwelveMebibytes() {
      byte[] largest = noise(12 * 1024 * 1024);
      assertThat(
              XlsxArchive.open(workbookWith("xl/media/image1.png", largest, STORED).bytes())
                  .byName())
          .hasSize(4);

      assertUnsafe(
          workbookWith("xl/media/image1.png", Arrays.copyOf(largest, largest.length + 1), STORED)
              .bytes());
    }

    @Test
    void partsThatAddUpToMoreThanThirtyTwoMebibytes() {
      byte[] part = noise(8 * 1024 * 1024);
      ZipFile most = workbook();
      for (int n = 0; n < 3; n++) {
        most.add("xl/media/image" + n + ".png", part, STORED);
      }
      int rest = 32 * 1024 * 1024 - 3 * part.length - 2 * XML.length - SHEET_XML.length;
      ZipFile full = most;
      assertThat(
              XlsxArchive.open(
                      full.add("xl/media/last.png", Arrays.copyOf(part, rest), STORED)
                          .close()
                          .bytes())
                  .byName())
          .hasSize(7);

      ZipFile over = workbook();
      for (int n = 0; n < 3; n++) {
        over.add("xl/media/image" + n + ".png", part, STORED);
      }
      assertUnsafe(
          over.add("xl/media/last.png", Arrays.copyOf(part, rest + 1), STORED).close().bytes());
    }

    @Test
    void aPartThatUnpacksToMoreThanTwoHundredTimesItsSize() {
      // anything packed into less than 256 bytes may unpack to 51 200
      assertThat(ZipFile.deflate(new byte[51_200]).length).isLessThan(256);
      assertThat(
              XlsxArchive.open(workbookWith("xl/media/a.png", new byte[51_200], DEFLATED).bytes())
                  .byName())
          .hasSize(4);
      assertUnsafe(workbookWith("xl/media/a.png", new byte[51_201], DEFLATED).bytes());

      assertUnsafe(workbookWith("xl/media/a.png", new byte[4 * 1024 * 1024], DEFLATED).bytes());
      // 20 000 bytes that do not pack, then zeros that pack to next to nothing
      byte[] allowed = Arrays.copyOf(noise(20_000), 20_000 * 200);
      assertThat(ZipFile.deflate(allowed).length).isBetween(20_000, 25_000);
      assertThat(
              XlsxArchive.open(workbookWith("xl/media/a.png", allowed, DEFLATED).bytes()).byName())
          .hasSize(4);
      byte[] tooMuch = Arrays.copyOf(allowed, 6_000_000);
      assertThat(ZipFile.deflate(tooMuch).length * 200L).isLessThan(tooMuch.length);
      assertUnsafe(workbookWith("xl/media/a.png", tooMuch, DEFLATED).bytes());
    }
  }

  @Test
  void whateverIsDoneToAnArchiveItIsOpenedOrRefusedAndNothingElse() {
    ZipFile zip =
        new ZipFile()
            .add(TYPES, XML, STORED)
            .add(WORKBOOK, XML, DEFLATED, true, new byte[0])
            .add(SHEET, SHEET_XML, DEFLATED)
            .close();
    byte[] whole = zip.bytes();
    Map<String, byte[]> untouched = XlsxArchive.open(whole).byName();
    int opened = 0;
    for (int at = 0; at < whole.length; at++) {
      for (int change : List.of(0x01, 0x80, 0xff)) {
        byte[] changed = whole.clone();
        changed[at] ^= (byte) change;
        opened += opensUnchangedOrIsRefused(changed, untouched);
      }
      opened += opensUnchangedOrIsRefused(Arrays.copyOf(whole, at), untouched);
    }
    // what may change without harm: version numbers, dates and file attributes
    // (and a bit of padding at the end of packed data); twenty such bytes a part
    assertThat(opened).isBetween(1, 200);
  }

  /** Whatever opens must hold exactly what the untouched archive holds. */
  private static int opensUnchangedOrIsRefused(byte[] file, Map<String, byte[]> untouched) {
    try {
      Map<String, byte[]> parts = XlsxArchive.open(file).byName();
      assertThat(parts.keySet()).containsExactlyElementsOf(untouched.keySet());
      untouched.forEach((name, data) -> assertThat(parts.get(name)).as(name).isEqualTo(data));
      return 1;
    } catch (ApplicationException refused) {
      assertThat(refused.code()).isEqualTo(ErrorCode.INVALID_IMPORT_FILE);
      return 0;
    }
  }
}
