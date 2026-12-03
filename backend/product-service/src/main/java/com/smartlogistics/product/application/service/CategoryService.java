package com.smartlogistics.product.application.service;

import com.smartlogistics.product.application.command.CategoryCommand;
import com.smartlogistics.product.domain.exception.CategoryNotFoundException;
import com.smartlogistics.product.domain.exception.DuplicateCategoryException;
import com.smartlogistics.product.domain.model.Category;
import com.smartlogistics.product.domain.repository.CategoryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class CategoryService {

    private final CategoryRepository categories;
    private final Clock clock;

    public CategoryService(CategoryRepository categories, Clock clock) {
        this.categories = categories;
        this.clock = clock;
    }

    @Transactional
    public Category create(CategoryCommand cmd) {
        Category category = Category.create(cmd.name(), cmd.description(), Instant.now(clock));
        if (categories.existsByName(category.getName())) {
            throw new DuplicateCategoryException(category.getName());
        }
        return categories.save(category);
    }

    @Transactional
    public Category update(UUID id, CategoryCommand cmd) {
        Category category = get(id);
        category.update(cmd.name(), cmd.description(), Instant.now(clock));
        if (categories.existsByNameAndIdNot(category.getName(), id)) {
            throw new DuplicateCategoryException(category.getName());
        }
        return categories.save(category);
    }

    @Transactional(readOnly = true)
    public Category get(UUID id) {
        return categories.findById(id).orElseThrow(() -> new CategoryNotFoundException(id));
    }

    @Transactional(readOnly = true)
    public List<Category> list() {
        return categories.findAll();
    }
}
