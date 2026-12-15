package uz.obo.platform.ordering.infrastructure;

import java.time.Instant;
import java.util.Optional;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.ordering.domain.Buyer;
import uz.obo.platform.ordering.domain.CheckoutContext;
import uz.obo.platform.ordering.domain.CheckoutRepository;

@Repository
class JpaCheckoutRepository implements CheckoutRepository {

  private final CheckoutContextJpaRepository contexts;
  private final CheckoutQuoteJpaRepository quotes;

  JpaCheckoutRepository(CheckoutContextJpaRepository contexts, CheckoutQuoteJpaRepository quotes) {
    this.contexts = contexts;
    this.quotes = quotes;
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<CheckoutContext> findContext(String tokenHash) {
    return contexts.findById(tokenHash).map(CheckoutContextEntity::toDomain);
  }

  @Override
  @Transactional
  public void createContext(CheckoutContext context) {
    contexts.save(new CheckoutContextEntity(context));
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public Optional<CheckoutContext> lockContext(String tokenHash) {
    return contexts.lockById(tokenHash).map(CheckoutContextEntity::toDomain);
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void saveQuote(
      String tokenHash,
      Buyer buyer,
      String requestJson,
      String snapshotJson,
      Instant now,
      Instant expiresAt) {
    quotes.save(
        new CheckoutQuoteEntity(tokenHash, buyer, requestJson, snapshotJson, now, expiresAt));
  }
}
