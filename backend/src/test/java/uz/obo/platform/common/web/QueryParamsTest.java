package uz.obo.platform.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.Failures.assertFailsWith;

import org.junit.jupiter.api.Test;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import uz.obo.platform.common.error.ErrorCode;

class QueryParamsTest {

  @Test
  void readsAcceptedParameters() {
    QueryParams params = QueryParams.of(query("page", "2"), "page", "limit");

    assertThat(params.get("page")).contains("2");
    assertThat(params.get("limit")).isEmpty();
    assertThat(params.require("page")).isEqualTo("2");
  }

  @Test
  void rejectsAParameterTheEndpointDoesNotKnow() {
    assertFailsWith(ErrorCode.INVALID_REQUEST, () -> QueryParams.of(query("tier", "WHOLESALE")));
    assertFailsWith(
        ErrorCode.INVALID_REQUEST, () -> QueryParams.of(query("Page", "2"), "page", "limit"));
  }

  @Test
  void rejectsAParameterGivenTwice() {
    MultiValueMap<String, String> twice = query("page", "1");
    twice.add("page", "2");

    assertFailsWith(ErrorCode.INVALID_REQUEST, () -> QueryParams.of(twice, "page"));
  }

  @Test
  void rejectsAMissingRequiredParameter() {
    QueryParams params = QueryParams.of(new LinkedMultiValueMap<>(), "unit");

    assertFailsWith(ErrorCode.INVALID_REQUEST, () -> params.require("unit"));
  }

  private static MultiValueMap<String, String> query(String name, String value) {
    MultiValueMap<String, String> query = new LinkedMultiValueMap<>();
    query.add(name, value);
    return query;
  }
}
