package uz.obo.platform.common.web;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.util.MultiValueMap;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;

/**
 * The query string of a request, checked against the parameters the endpoint accepts. A parameter
 * the endpoint does not know, or one given twice, makes the whole request invalid: a typo must not
 * silently return unfiltered data.
 */
public final class QueryParams {

  private final MultiValueMap<String, String> values;

  private QueryParams(MultiValueMap<String, String> values) {
    this.values = values;
  }

  /**
   * @param accepted the parameter names of the endpoint; none means it takes no query string
   */
  public static QueryParams of(MultiValueMap<String, String> query, String... accepted) {
    Set<String> known = Set.of(accepted);
    for (Map.Entry<String, List<String>> parameter : query.entrySet()) {
      if (!known.contains(parameter.getKey()) || parameter.getValue().size() != 1) {
        throw new ApplicationException(ErrorCode.INVALID_REQUEST);
      }
    }
    return new QueryParams(query);
  }

  public Optional<String> get(String name) {
    return Optional.ofNullable(values.getFirst(name));
  }

  public String require(String name) {
    return get(name).orElseThrow(() -> new ApplicationException(ErrorCode.INVALID_REQUEST));
  }
}
