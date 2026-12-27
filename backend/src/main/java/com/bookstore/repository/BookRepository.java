package com.bookstore.repository;

import com.bookstore.domain.BookEntity;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface BookRepository extends JpaRepository<BookEntity, String>,
        JpaSpecificationExecutor<BookEntity> {
    Optional<BookEntity> findByName(String name);
}
