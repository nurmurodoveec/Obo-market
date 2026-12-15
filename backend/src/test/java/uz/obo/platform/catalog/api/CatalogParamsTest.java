package uz.obo.platform.catalog.api;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.Failures.assertFailsWith;

import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import uz.obo.platform.catalog.api.CatalogParams.ProductSearch;
import uz.obo.platform.catalog.api.CatalogParams.QuoteRequest;
import uz.obo.platform.catalog.domain.ProductFilter;
import uz.obo.platform.catalog.domain.SaleUnit;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.web.QueryParams;

class CatalogParamsTest {

  private static final String CATEGORY = "5a000000-0000-4000-8000-000000000001";

  @Test
  void aSearchWithoutParametersIsTheFirstPageOfEverything() {
    assertThat(search()).isEqualTo(new ProductSearch(ProductFilter.all(), new PageQuery(1, 24)));
  }

  @Test
  void readsEveryParameter() {
    String text = "  O‘zbek печенье 478000 ' OR 1=1 --  ";

    ProductSearch search =
        search("page", "11", "limit", "100", "query", text, "category", CATEGORY, "active", "true");

    assertThat(search.page()).isEqualTo(new PageQuery(11, 100));
    assertThat(search.filter().text()).contains("O‘zbek печенье 478000 ' OR 1=1 --");
    assertThat(search.filter().categoryId()).contains(UUID.fromString(CATEGORY));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "page=0",
        "page=-1",
        "page=1.5",
        "page=1e3",
        "page=01",
        "page= 1",
        "page=Infinity",
        "page=99999999999999999999",
        "limit=0",
        "limit=101",
        "limit=1.1",
        "limit=-1",
        "limit=NaN",
        "limit=1000",
        "category=invalid",
        "category=5a000000-0000-0000-0000-000000000001",
        "active=false",
        "active=TRUE",
        "active="
      })
  void rejectsAnythingNotInTheDocumentedForm(String parameter) {
    String[] nameAndValue = parameter.split("=", 2);

    assertFailsWith(ErrorCode.INVALID_REQUEST, () -> search(nameAndValue[0], nameAndValue[1]));
  }

  @Test
  void refusesPagesDeeperThanOneMillionRows() {
    assertThat(search("page", "1000001", "limit", "1").page().offset()).isEqualTo(1_000_000);
    assertFailsWith(ErrorCode.INVALID_REQUEST, () -> search("page", "1000002", "limit", "1"));
    assertFailsWith(ErrorCode.INVALID_REQUEST, () -> search("page", "10002", "limit", "100"));
  }

  @Test
  void searchTextIsTrimmedAndBlankTextMeansNoFilter() {
    assertThat(search("query", "  kakao \t").filter().text()).contains("kakao");
    assertThat(search("query", "   ").filter().text()).isEmpty();
    assertThat(search("query", "").filter().text()).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"a", "т", "😀"})
  void searchTextMayBeTwoHundredCharactersInAnyScript(String character) {
    String longest = character.repeat(200);

    assertThat(search("query", longest).filter().text()).contains(longest);
    assertFailsWith(ErrorCode.INVALID_REQUEST, () -> search("query", longest + character));
  }

  @ParameterizedTest
  @ValueSource(strings = {"a\u0000b", "a\nb", "a\u007fb"})
  void searchTextMayNotContainControlCharacters(String text) {
    assertFailsWith(ErrorCode.INVALID_REQUEST, () -> search("query", text));
  }

  @Test
  void readsAQuoteRequest() {
    assertThat(quote("unit", "BLOCK", "quantity", "12"))
        .isEqualTo(new QuoteRequest(SaleUnit.BLOCK, 12));
    assertThat(quote("unit", "BOX", "quantity", "9999999999").quantity()).isEqualTo(9_999_999_999L);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "unit=box&quantity=1",
        "unit=PALLET&quantity=1",
        "unit=&quantity=1",
        "unit=BOX&quantity=0",
        "unit=BOX&quantity=01",
        "unit=BOX&quantity=1.0",
        "unit=BOX&quantity=-3",
        "unit=BOX&quantity=2e3",
        "unit=BOX&quantity=10000000000",
        "unit=BOX",
        "quantity=1"
      })
  void rejectsAMalformedQuoteRequest(String queryString) {
    String[] flat = Optional.of(queryString).map(value -> value.split("[=&]", -1)).orElseThrow();

    assertFailsWith(ErrorCode.INVALID_REQUEST, () -> quote(flat));
  }

  @Test
  void acceptsUuidsInEitherCaseAndRejectsEverythingElse() {
    assertThat(CatalogParams.uuid(CATEGORY)).isEqualTo(UUID.fromString(CATEGORY));
    assertThat(CatalogParams.uuid(CATEGORY.toUpperCase())).isEqualTo(UUID.fromString(CATEGORY));
    assertFailsWith(ErrorCode.INVALID_REQUEST, () -> CatalogParams.uuid("not-a-uuid"));
    assertFailsWith(ErrorCode.INVALID_REQUEST, () -> CatalogParams.uuid("1-1-1-1-1"));
    assertFailsWith(ErrorCode.INVALID_REQUEST, () -> CatalogParams.uuid(CATEGORY + " "));
  }

  private static ProductSearch search(String... namesAndValues) {
    return CatalogParams.productSearch(
        QueryParams.of(query(namesAndValues), "page", "limit", "query", "category", "active"));
  }

  private static QuoteRequest quote(String... namesAndValues) {
    return CatalogParams.quoteRequest(QueryParams.of(query(namesAndValues), "unit", "quantity"));
  }

  private static MultiValueMap<String, String> query(String... namesAndValues) {
    MultiValueMap<String, String> query = new LinkedMultiValueMap<>();
    for (int i = 0; i < namesAndValues.length; i += 2) {
      query.add(namesAndValues[i], namesAndValues[i + 1]);
    }
    return query;
  }
}
