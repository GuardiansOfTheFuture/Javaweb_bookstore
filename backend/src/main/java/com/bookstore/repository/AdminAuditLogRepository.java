package com.bookstore.repository;

import com.bookstore.domain.AdminAuditLogEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/** 审计只读：只提供按时间倒序的分页查询，不提供删除/修改入口（Repository 基类方法不在接口层暴露给控制器）。 */
public interface AdminAuditLogRepository extends JpaRepository<AdminAuditLogEntity, String> {
    Page<AdminAuditLogEntity> findAllByOrderByCreatedAtDescIdDesc(Pageable pageable);

    Page<AdminAuditLogEntity> findByActionOrderByCreatedAtDescIdDesc(String action, Pageable pageable);
}
