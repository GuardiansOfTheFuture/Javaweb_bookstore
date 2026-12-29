package com.bookstore.repository;

import com.bookstore.domain.UserAddressEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserAddressRepository extends JpaRepository<UserAddressEntity, String> {

    /** 本人全部地址行；排序与默认互斥由 AddressService 在同一事务内处理。 */
    List<UserAddressEntity> findByUserId(String userId);

    /**
     * 本人地址服务端分页 + 关键词筛选（JPQL，H2 与 MySQL 8 通用，与通知/审计日志分页同一模式）：
     * - userId 只取登录态，仅本人行；
     * - pattern 已由服务层 trim + 小写 + escapeLike 转义并拼好 %pattern%：匹配收货人、电话、省/市/区、
     *   详细地址或标签（可空，coalesce 兜底）子串（大小写不敏感，转义符 '!' 防 %/_ 通配注入）；
     * - 排序与旧全量列表一致：默认地址排第一，其余 createdAt 倒序、id 倒序稳定兜底；
     *   分页由 Pageable 交数据库 LIMIT/OFFSET，countQuery 与数据查询共用同一 WHERE，
     *   totalElements 为筛选后条数。
     */
    @Query(value = "select a from UserAddressEntity a"
            + " where a.userId = :userId"
            + " and (:hasPattern = false"
            + "   or lower(a.receiver) like :pattern escape '!'"
            + "   or lower(a.phone) like :pattern escape '!'"
            + "   or lower(a.province) like :pattern escape '!'"
            + "   or lower(a.city) like :pattern escape '!'"
            + "   or lower(a.district) like :pattern escape '!'"
            + "   or lower(a.detail) like :pattern escape '!'"
            + "   or lower(coalesce(a.label, '')) like :pattern escape '!')"
            + " order by case when a.isDefault = true then 0 else 1 end asc,"
            + " a.createdAt desc, a.id desc",
            countQuery = "select count(a) from UserAddressEntity a"
                    + " where a.userId = :userId"
                    + " and (:hasPattern = false"
                    + "   or lower(a.receiver) like :pattern escape '!'"
                    + "   or lower(a.phone) like :pattern escape '!'"
                    + "   or lower(a.province) like :pattern escape '!'"
                    + "   or lower(a.city) like :pattern escape '!'"
                    + "   or lower(a.district) like :pattern escape '!'"
                    + "   or lower(a.detail) like :pattern escape '!'"
                    + "   or lower(coalesce(a.label, '')) like :pattern escape '!')")
    Page<UserAddressEntity> findPage(@Param("userId") String userId,
                                     @Param("hasPattern") boolean hasPattern,
                                     @Param("pattern") String pattern,
                                     Pageable pageable);

    /**
     * 只按 (id, user_id) 定位本人行：他人地址与不存在的 id 得到同一个空结果，
     * 由服务层统一返回 404 人话提示，绝不泄露他人地址存在性、也绝不改到别人数据。
     */
    Optional<UserAddressEntity> findByIdAndUserId(String id, String userId);

    long countByUserId(String userId);
}
