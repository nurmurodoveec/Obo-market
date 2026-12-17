package uz.obo.platform.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import jakarta.persistence.EntityManager;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import uz.obo.platform.catalog.domain.Packaging;
import uz.obo.platform.catalog.domain.management.CatalogAdministration;
import uz.obo.platform.catalog.domain.management.ManagedProduct;
import uz.obo.platform.catalog.domain.management.PersonalPrices;
import uz.obo.platform.catalog.domain.management.ProductDraft;
import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.SaleUnit;
import uz.obo.platform.testing.CatalogFixture;
import uz.obo.platform.testing.IdentityFixture;

/**
 * A personal price and a change of its product's packaging, made at the same moment, tried with a
 * second database connection. Each must be measured against the other; whichever comes second is
 * stopped by the database and, in the application, run again on what is true by then.
 *
 * <p>Not transactional on purpose: the two sides need data both can see. What it stores it removes
 * again, and the operation under test is always rolled back, so that it leaves no audit line even
 * if it wrongly succeeds.
 */
@SpringBootTest
@ActiveProfiles("test")
class PersonalPriceOrderingIT {

  @Autowired DataSource dataSource;
  @Autowired JdbcClient jdbc;
  @Autowired EntityManager entityManager;
  @Autowired PlatformTransactionManager transactions;
  @Autowired PersonalPrices personalPrices;
  @Autowired CatalogAdministration catalog;

  UUID category;
  UUID customerUser;
  UUID customer;
  UUID administrator;

  /** Type B: a box of 60 pieces, so its box must cost at least 30 so'm. */
  UUID wafers;

  @BeforeEach
  void storeAProductAndACustomer() {
    new TransactionTemplate(transactions)
        .executeWithoutResult(status -> {
          IdentityFixture identity = new IdentityFixture(jdbc, entityManager);
          CatalogFixture fixture = new CatalogFixture(jdbc);
          administrator = identity.admin("ordering-owner");
          customerUser = identity.customer("+998907770011", "Tartib mijozi");
          customer = identity.customerId(customerUser);
          category = fixture.category("Тартиб", 990);
          wafers = fixture.typeB("ORDERING-WF", category).create();
        });
  }

  @AfterEach
  void removeWhatWasStored() {
    new TransactionTemplate(transactions)
        .executeWithoutResult(status -> {
          jdbc.sql("DELETE FROM customer_price_overrides WHERE product_id = ?")
              .param(wafers)
              .update();
          jdbc.sql("DELETE FROM product_prices WHERE product_id = ?").param(wafers).update();
          jdbc.sql("DELETE FROM products WHERE id = ?").param(wafers).update();
          jdbc.sql("DELETE FROM categories WHERE id = ?").param(category).update();
          jdbc.sql("DELETE FROM customers WHERE id = ?").param(customer).update();
          jdbc.sql("DELETE FROM users WHERE id IN (?, ?)")
              .params(customerUser, administrator)
              .update();
        });
  }

  @Test
  void aPriceAgreedWhileTheProductWasBeingChangedIsNotMeasuredAgainstThePackagingOfBefore()
      throws SQLException {
    Throwable outcome =
        afterLookingAtTheProduct(() -> {
          // Meanwhile the box grows to 100 pieces: now it must cost at least 50 so'm.
          elsewhere("UPDATE products SET pieces_per_box = 100 WHERE id = '%s'", wafers);
          // By the picture this transaction has, the box holds 60 and 30 so'm is enough.
          return personalPrices.agree(
              customer,
              wafers,
              SaleUnit.BOX,
              Uzs.of(30),
              Optional.empty(),
              administrator,
              Instant.now());
        });

    assertThat(outcome).isInstanceOf(ConcurrencyFailureException.class);
    assertThat(stored("customer_price_overrides")).isZero();
  }

  @Test
  void aProductChangedWhileAPriceWasBeingAgreedIsNotCheckedWithoutThatPrice() throws SQLException {
    ManagedProduct product = catalog.product(wafers).orElseThrow();
    ProductDraft grown =
        new ProductDraft(
            product.sku(),
            product.barcode(),
            product.categoryId(),
            product.names().ru(),
            product.names().uz(),
            Optional.empty(),
            Optional.empty(),
            product.descriptionRu(),
            product.descriptionUz(),
            Packaging.typeB(100),
            product.active(),
            product.retail(),
            product.wholesale(),
            Optional.empty());

    Throwable outcome =
        afterLookingAtTheProduct(() -> {
          // Meanwhile a box price of 30 so'm is agreed, which suits the box of 60 pieces:
          // what agreeing a price does to the two tables, done here by hand.
          elsewhere(
              "WITH held AS (UPDATE products SET version = version WHERE id = '%1$s'"
                  + " RETURNING id, pack_type)"
                  + " INSERT INTO customer_price_overrides (customer_id, product_id,"
                  + " pack_type, unit, special_price_uzs)"
                  + " SELECT '%2$s', id, pack_type, 'BOX', 30 FROM held",
              wafers, customer);
          // By the picture this transaction has, the product has no personal price at all.
          return catalog.updateProduct(wafers, grown, 1, administrator, Instant.now());
        });

    assertThat(outcome).isInstanceOf(ConcurrencyFailureException.class);
    assertThat(
            jdbc.sql("SELECT pieces_per_box FROM products WHERE id = ?")
                .param(wafers)
                .query(Integer.class)
                .single())
        .isEqualTo(60);
  }

  /**
   * Runs {@code work} in a transaction of the kind the application uses, after that transaction has
   * taken its picture of the data, and rolls it back whatever comes of it.
   *
   * @return what {@code work} failed with, or {@code null}
   */
  private Throwable afterLookingAtTheProduct(Supplier<Object> work) {
    TransactionTemplate snapshot = new TransactionTemplate(transactions);
    snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    return snapshot.execute(status -> {
      status.setRollbackOnly();
      assertThat(stored("products")).isEqualTo(1);
      return catchThrowable(work::get);
    });
  }

  /** A change made and committed on another connection. */
  private void elsewhere(String sql, Object... values) {
    try (Connection other = dataSource.getConnection();
        Statement statement = other.createStatement()) {
      other.setAutoCommit(true);
      statement.execute(sql.formatted(values));
    } catch (SQLException failed) {
      throw new IllegalStateException(failed);
    }
  }

  private long stored(String table) {
    return jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single();
  }
}
