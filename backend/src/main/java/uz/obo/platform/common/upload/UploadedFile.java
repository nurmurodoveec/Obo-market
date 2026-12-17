package uz.obo.platform.common.upload;

import java.util.Base64;
import java.util.regex.Pattern;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;

/** A file sent inside a JSON body: the name it had on the sender's device and its content. */
public final class UploadedFile {

  private static final Pattern UNSAFE_IN_A_NAME = Pattern.compile("[\\\\/:\\u0000-\\u001f\\u007f]");
  private static final int MAX_NAME_LENGTH = 160;

  private UploadedFile() {}

  /**
   * The file as it was on the sender's device.
   *
   * @param filename a plain file name, not a path
   * @param contentBase64 the file in canonical base64
   * @param maxBytes the largest file accepted
   * @throws ApplicationException {@code INVALID_UPLOAD} when the name or the encoding is not
   *     acceptable, or the file is empty or larger than {@code maxBytes}
   */
  public static byte[] decode(String filename, String contentBase64, int maxBytes) {
    int maxBase64Length = (maxBytes + 2) / 3 * 4;
    if (filename.isEmpty()
        || filename.length() > MAX_NAME_LENGTH
        || UNSAFE_IN_A_NAME.matcher(filename).find()
        || contentBase64.length() > maxBase64Length) {
      throw new ApplicationException(ErrorCode.INVALID_UPLOAD);
    }
    byte[] file;
    try {
      file = Base64.getDecoder().decode(contentBase64);
    } catch (IllegalArgumentException notBase64) {
      throw new ApplicationException(ErrorCode.INVALID_UPLOAD);
    }
    // One file has one encoding: a text that decodes to it but is spelled differently (without
    // its padding, or with loose bits in its last character) is refused.
    if (file.length == 0
        || file.length > maxBytes
        || !Base64.getEncoder().encodeToString(file).equals(contentBase64)) {
      throw new ApplicationException(ErrorCode.INVALID_UPLOAD);
    }
    return file;
  }
}
