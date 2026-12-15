package uz.obo.platform.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.Failures.assertFailsWith;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import uz.obo.platform.common.error.ErrorCode;

class FieldsTest {

  @Test
  void readsTextAndFlags() {
    Fields fields = Fields.exactly(Map.of("name", "Aziz", "active", true), "name", "active");

    assertThat(fields.text("name")).isEqualTo("Aziz");
    assertThat(fields.flag("active")).isTrue();
  }

  @Test
  void anObjectWithoutFieldsIsAShapeToo() {
    Fields.exactly(Map.of());

    assertFailsWith(ErrorCode.INVALID_REQUEST, () -> Fields.exactly(Map.of("force", true)));
  }

  @Test
  void refusesAMissingOrAnUnknownField() {
    assertFailsWith(
        ErrorCode.INVALID_REQUEST, () -> Fields.exactly(Map.of("name", "Aziz"), "name", "active"));
    assertFailsWith(
        ErrorCode.INVALID_REQUEST,
        () -> Fields.exactly(Map.of("name", "Aziz", "role", "ADMIN"), "name"));
    assertFailsWith(ErrorCode.INVALID_REQUEST, () -> Fields.exactly(null, "name"));
  }

  @Test
  void refusesAFieldOfAnotherJsonType() {
    Map<String, Object> body = new HashMap<>();
    body.put("name", 42);
    body.put("active", "true");
    body.put("note", null);
    Fields fields = Fields.exactly(body, "name", "active", "note");

    assertFailsWith(ErrorCode.INVALID_REQUEST, () -> fields.text("name"));
    assertFailsWith(ErrorCode.INVALID_REQUEST, () -> fields.flag("active"));
    assertFailsWith(ErrorCode.INVALID_REQUEST, () -> fields.text("note"));
    assertFailsWith(ErrorCode.INVALID_REQUEST, () -> fields.flag("note"));
  }
}
