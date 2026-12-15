package uz.obo.platform.common.web;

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

  private Fields(Map<String, Object> values) {
    this.values = values;
  }

  /**
   * @param names the fields the object must have, and the only ones it may have
   * @throws ApplicationException {@code INVALID_REQUEST} when the object has other fields or lacks
   *     one of these
   */
  public static Fields exactly(Map<String, Object> body, String... names) {
    if (body == null || !body.keySet().equals(Set.of(names))) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST);
    }
    return new Fields(body);
  }

  public String text(String name) {
    return read(name, String.class);
  }

  public boolean flag(String name) {
    return read(name, Boolean.class);
  }

  private <T> T read(String name, Class<T> type) {
    Object value = values.get(name);
    if (!type.isInstance(value)) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST);
    }
    return type.cast(value);
  }
}
