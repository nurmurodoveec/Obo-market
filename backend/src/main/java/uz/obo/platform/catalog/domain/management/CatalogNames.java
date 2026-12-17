package uz.obo.platform.catalog.domain.management;

import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The name of a product or a category in the shop's four languages, as the administrator keeps
 * them. Nothing is ever translated automatically: a name that is not given stays empty.
 *
 * @param ru Russian; may be blank
 * @param uz Uzbek, Latin script; may be blank only on records older than this rule
 * @param uzc Uzbek, Cyrillic script; may be {@code null}
 * @param en English; may be {@code null}
 */
public record CatalogNames(String ru, String uz, String uzc, String en) {

  public CatalogNames {
    ru = ru == null ? "" : ru;
    uz = uz == null ? "" : uz;
  }

  /** Whether there is a name in any language. */
  public boolean hasAny() {
    return Stream.of(ru, uz, uzc, en).anyMatch(name -> !clean(name).isEmpty());
  }

  /**
   * Whether saving these names needs an Uzbek name that is missing: always for something new, and
   * for something that exists as soon as any of its names changes. Old records without an Uzbek
   * name can still be saved as long as their names are left alone.
   *
   * @param previous the names stored now; {@code null} for something new
   */
  public boolean lacksRequiredUzbek(CatalogNames previous) {
    if (!clean(uz).isEmpty()) {
      return false;
    }
    return previous == null
        || !clean(ru).equals(clean(previous.ru))
        || !clean(uz).equals(clean(previous.uz))
        || !clean(uzc).equals(clean(previous.uzc))
        || !clean(en).equals(clean(previous.en));
  }

  /**
   * A name that may be left out of a change: sent as text it replaces the stored one, sent as
   * nothing it clears it, and not sent at all it leaves the stored one alone.
   *
   * @param sent empty when the name was not sent; holding empty when it was sent as nothing
   */
  static String sentOrKept(Optional<Optional<String>> sent, String stored) {
    return sent.isPresent() ? sent.get().orElse(null) : stored;
  }

  private static String clean(String name) {
    return Objects.requireNonNullElse(name, "").strip();
  }
}
