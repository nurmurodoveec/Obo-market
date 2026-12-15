package uz.obo.platform.catalog.infrastructure;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface ProductJpaRepository extends Repository<ProductEntity, UUID> {

  /**
   * @param pattern a LIKE pattern in which {@code !} escapes {@code %}, {@code _} and itself, or
   *     {@code null} for no text filter
   */
  @Query(
      """
      select p from ProductEntity p
      where p.active = true
        and p.category.active = true
        and (:categoryId is null or p.categoryId = :categoryId)
        and (:pattern is null
          or p.nameRu ilike :pattern escape '!'
          or p.nameUz ilike :pattern escape '!'
          or p.nameUzc ilike :pattern escape '!'
          or p.nameEn ilike :pattern escape '!'
          or p.sku ilike :pattern escape '!'
          or p.barcode ilike :pattern escape '!')
      order by p.nameRu, p.id
      """)
  Page<ProductEntity> findOnSale(UUID categoryId, String pattern, Pageable pageable);

  @Query(
      """
      select p from ProductEntity p
      where p.id in :ids and p.active = true and p.category.active = true
      """)
  List<ProductEntity> findOnSaleByIdIn(Collection<UUID> ids);

  @Query(
      """
      select p from ProductEntity p
      where p.id = :id and p.active = true and p.category.active = true
      """)
  Optional<ProductEntity> findOnSaleById(UUID id);
}
