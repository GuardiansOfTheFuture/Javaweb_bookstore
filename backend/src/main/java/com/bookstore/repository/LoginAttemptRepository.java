package com.bookstore.repository;

import com.bookstore.domain.LoginAttemptEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** 按用户名主键读写失败计数与锁定状态；只存用户名/次数/时间，绝不存口令。 */
public interface LoginAttemptRepository extends JpaRepository<LoginAttemptEntity, String> {
}
