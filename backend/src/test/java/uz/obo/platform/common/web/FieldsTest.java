package uz.obo.platform.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static uz.obo.platform.testing.Failures.assertFailsWith;

import java.util.HashMap;
import java.util.List;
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

  @Test
  void readsWholeNumbersAndListsOfText() {
    Map<String, Object> body = new HashMap<>();
    body.put("version", 7);
    body.put("asDecimal", 3.0);
    body.put("tags", List.of("a", "b"));
    body.put("none", List.of());
    Fields fields = Fields.exactly(body, "version", "asDecimal", "tags", "none");

    assertThat(fields.integer("version")).isEqualTo(7);
    assertThat(fields.integer("asDecimal")).isEqualTo(3);
    assertThat(fields.texts("tags")).containsExactly("a", "b");
    assertThat(fields.texts("none")).isEmpty();
  }

  @Test
  void refusesNumbersThatAreNotWholeOrDoNotFitAndListsOfOtherThings() {
    Map<String, Object> body = new HashMap<>();
    body.put("half", 1.5);
    body.put("huge", 2_147_483_648L);
    body.put("text", "7");
    body.put("mixed", List.of("a", 1));
    body.put("single", "a");
    Fields fields = Fields.exactly(body, "half", "huge", "text", "mixed", "single");

    assertFailsWith(ErrorCode.INVALID_REQUEST, () -> fields.integer("half"));
    assertFailsWith(ErrorCode.INVALID_REQUEST, () -> fields.integer("huge"));
    assertFailsWith(ErrorCode.INVALID_REQUEST, () -> fields.integer("text"));
    assertFailsWith(ErrorCode.INVALID_REQUEST, () -> fields.texts("mixed"));
    assertFailsWith(ErrorCode.INVALID_REQUEST, () -> fields.texts("single"));
  }

  @Test
  void wordsItsRefusalTheWayTheEndpointAsks() {
    assertThatThrownBy(() -> Fields.exactly("Not like this", Map.of("extra", 1)))
        .hasMessage("Not like this");
    assertThatThrownBy(() -> Fields.exactly("Not like this", Map.of("n", "x"), "n").integer("n"))
        .hasMessage("Not like this");
    assertThatThrownBy(() -> Fields.exactly(Map.of("extra", 1)))
        .hasMessage("The request is invalid");
  }
}
