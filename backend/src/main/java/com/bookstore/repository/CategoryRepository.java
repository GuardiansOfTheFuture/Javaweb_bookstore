package com.bookstore.repository;

import com.bookstore.domain.CategoryEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CategoryRepository extends JpaRepository<CategoryEntity, String> {
    List<CategoryEntity> findAllByOrderByNameAsc();
    Optional<CategoryEntity> findByName(String name);
}
