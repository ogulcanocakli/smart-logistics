package com.smartlogistics.product.infrastructure.persistence;

import com.smartlogistics.product.domain.model.Category;
import com.smartlogistics.product.domain.repository.CategoryRepository;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
class CategoryRepositoryAdapter implements CategoryRepository {

    private final SpringDataCategoryRepository jpa;

    CategoryRepositoryAdapter(SpringDataCategoryRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public Category save(Category category) {
        CategoryEntity entity = jpa.findById(category.getId()).orElseGet(() -> new CategoryEntity(category.getId()));
        entity.setName(category.getName());
        entity.setDescription(category.getDescription());
        entity.setCreatedAt(category.getCreatedAt());
        entity.setUpdatedAt(category.getUpdatedAt());
        return toDomain(jpa.saveAndFlush(entity));
    }

    @Override
    public Optional<Category> findById(UUID id) {
        return jpa.findById(id).map(CategoryRepositoryAdapter::toDomain);
    }

    @Override
    public boolean existsById(UUID id) {
        return jpa.existsById(id);
    }

    @Override
    public boolean existsByName(String name) {
        return jpa.existsByName(name);
    }

    @Override
    public boolean existsByNameAndIdNot(String name, UUID id) {
        return jpa.existsByNameAndIdNot(name, id);
    }

    @Override
    public List<Category> findAll() {
        return jpa.findAll(Sort.by("name")).stream().map(CategoryRepositoryAdapter::toDomain).toList();
    }

    private static Category toDomain(CategoryEntity e) {
        return Category.restore(e.getId(), e.getName(), e.getDescription(),
                e.getCreatedAt(), e.getUpdatedAt(), e.getVersion());
    }
}
