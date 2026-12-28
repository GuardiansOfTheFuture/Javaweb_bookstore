package com.bookstore.repository;

import com.bookstore.domain.UserAddressEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserAddressRepository extends JpaRepository<UserAddressEntity, String> {

    /** 本人全部地址行；排序与默认互斥由 AddressService 在同一事务内处理。 */
    List<UserAddressEntity> findByUserId(String userId);

    /**
     * 只按 (id, user_id) 定位本人行：他人地址与不存在的 id 得到同一个空结果，
     * 由服务层统一返回 404 人话提示，绝不泄露他人地址存在性、也绝不改到别人数据。
     */
    Optional<UserAddressEntity> findByIdAndUserId(String id, String userId);

    long countByUserId(String userId);
}
