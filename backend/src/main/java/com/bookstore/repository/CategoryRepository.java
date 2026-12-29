package com.bookstore.repository;

import com.bookstore.domain.CategoryEntity;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CategoryRepository extends JpaRepository<CategoryEntity, String> {
    /** 前台与后台分类列表统一展示顺序：sort_order 升序，同值按名称升序稳定兜底。 */
    List<CategoryEntity> findAllByOrderBySortOrderAscNameAsc();
    Optional<CategoryEntity> findByName(String name);

    /**
     * 删除前锁定分类父行（SELECT ... FOR UPDATE）：并发新增引用该分类的图书须持父行共享外键锁，
     * 会被本写锁阻塞到事务提交；提交后分类已删则外键拒绝插入，从而封住「复查为 0 后被并发塞入图书」的窗口。
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from CategoryEntity c where c.id = :id")
    Optional<CategoryEntity> findByIdForUpdate(@Param("id") String id);
}
