package uz.obo.platform.ordering.infrastructure;

import org.springframework.data.repository.Repository;

interface CheckoutQuoteJpaRepository extends Repository<CheckoutQuoteEntity, String> {

  CheckoutQuoteEntity save(CheckoutQuoteEntity quote);
}
