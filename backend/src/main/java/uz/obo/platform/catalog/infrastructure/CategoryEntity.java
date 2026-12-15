package uz.obo.platform.catalog.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import uz.obo.platform.catalog.domain.Category;

@Entity
@Table(name = "categories")
class CategoryEntity {

  @Id private UUID id;

  @Column(name = "name_ru", nullable = false)
  private String nameRu;

  @Column(name = "name_uz", nullable = false)
  private String nameUz;

  @Column(name = "name_uzc")
  private String nameUzc;

  @Column(name = "name_en")
  private String nameEn;

  @Column(name = "sort_order", nullable = false)
  private int sortOrder;

  @Column(nullable = false)
  private boolean active;

  protected CategoryEntity() {}

  Category toDomain() {
    return new Category(id, nameRu, nameUz, nameUzc, nameEn, sortOrder);
  }
}
