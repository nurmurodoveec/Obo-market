package uz.obo.platform.catalog.domain;

import java.util.Objects;
import java.util.stream.Stream;

/**
 * A product's name in the shop's four languages, as stored. Any of them may be blank.
 *
 * @param uz Uzbek, Latin script
 * @param ru Russian
 * @param uzc Uzbek, Cyrillic script
 * @param en English
 */
public record ProductNames(String uz, String ru, String uzc, String en) {

  /** The Uzbek name; when it is blank, the first name that is not, in the order ru, uzc, en. */
  public String uzOrFirstAvailable() {
    return firstNonBlank(uz, ru, uzc, en);
  }

  /** The Russian name; when it is blank, the first name that is not, in the order uz, uzc, en. */
  public String ruOrFirstAvailable() {
    return firstNonBlank(ru, uz, uzc, en);
  }

  private static String firstNonBlank(String... names) {
    return Stream.of(names)
        .filter(Objects::nonNull)
        .map(String::strip)
        .filter(name -> !name.isEmpty())
        .findFirst()
        .orElse("");
  }
}
