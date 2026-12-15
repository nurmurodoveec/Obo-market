package uz.obo.platform.common.web;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;

/**
 * A JSON object from a request body, read field by field. For bodies whose shape depends on one of
 * their own fields, or that are too small to deserve a type. As with typed bodies, a field that is
 * missing, unknown or of another JSON type makes the whole request invalid.
 */
public final class Fields {

  private final Map<String, Object> values;
  private final String invalidMessage;

  private Fields(Map<String, Object> values, String invalidMessage) {
    this.values = values;
    this.invalidMessage = invalidMessage;
  }

  /**
   * @param names the fields the object must have, and the only ones it may have
   * @throws ApplicationException {@code INVALID_REQUEST} when the object has other fields or lacks
   *     one of these
   */
  public static Fields exactly(Map<String, Object> body, String... names) {
    return exactly(ErrorCode.INVALID_REQUEST.message(), body, names);
  }

  /**
   * @param invalidMessage the message of every {@code INVALID_REQUEST} about this body, for
   *     endpoints that word it their own way
   */
  public static Fields exactly(String invalidMessage, Map<String, Object> body, String... names) {
    Fields fields = new Fields(body, invalidMessage);
    if (body == null || !body.keySet().equals(Set.of(names))) {
      throw fields.invalid();
    }
    return fields;
  }

  public String text(String name) {
    return read(name, String.class);
  }

  public boolean flag(String name) {
    return read(name, Boolean.class);
  }

  /**
   * A whole number that fits an {@code int}. {@code 3.0} is the number three; {@code "3"} is not.
   */
  public int integer(String name) {
    Number number = read(name, Number.class);
    double value = number.doubleValue();
    if (value != Math.rint(value) || value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
      throw invalid();
    }
    return (int) value;
  }

  /** A list of texts. */
  public List<String> texts(String name) {
    List<?> list = read(name, List.class);
    List<String> texts = new ArrayList<>(list.size());
    for (Object element : list) {
      if (!(element instanceof String text)) {
        throw invalid();
      }
      texts.add(text);
    }
    return texts;
  }

  public ApplicationException invalid() {
    return new ApplicationException(ErrorCode.INVALID_REQUEST, invalidMessage);
  }

  private <T> T read(String name, Class<T> type) {
    Object value = values.get(name);
    if (!type.isInstance(value)) {
      throw invalid();
    }
    return type.cast(value);
  }
}
