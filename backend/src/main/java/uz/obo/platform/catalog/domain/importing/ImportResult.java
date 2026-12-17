package uz.obo.platform.catalog.domain.importing;

/** What applying an import did: how many products it created and how many it changed. */
public record ImportResult(int created, int updated) {

  public int total() {
    return created + updated;
  }
}
