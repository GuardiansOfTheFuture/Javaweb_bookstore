package com.bookstore.repository;

import com.bookstore.domain.LoginAttemptEntity;
import java.time.LocalDateTime;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 按用户名主键读写失败计数与锁定状态；只存用户名/次数/时间，绝不存口令。 */
public interface LoginAttemptRepository extends JpaRepository<LoginAttemptEntity, String> {

    /**
     * 失败窗口过期行清理：批量删除「上次失败已出窗口且不在锁定期内」的行，返回删除行数。
     * 仍在锁定期内（lockedUntil > now）的行绝不误删——防配置锁定时长大于窗口时把锁定清掉；
     * 窗口内（lastFailedAt >= cutoff）行绝不误删，计数照常累积。
     */
    @Modifying
    @Query("delete from LoginAttemptEntity a where a.lastFailedAt < :cutoff"
            + " and (a.lockedUntil is null or a.lockedUntil <= :now)")
    int deleteStale(@Param("cutoff") LocalDateTime cutoff, @Param("now") LocalDateTime now);
}
