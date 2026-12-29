package com.bookstore.repository;

import com.bookstore.domain.StockAlertSubscriptionEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StockAlertSubscriptionRepository extends JpaRepository<StockAlertSubscriptionEntity, String> {
    /** 本人订阅列表，按订阅时间倒序（同刻 id 倒序兜底，稳定可复现）。 */
    List<StockAlertSubscriptionEntity> findByUserIdOrderByCreatedAtDescIdDesc(String userId);

    /** 幂等订阅/取消/状态查询的定位键，userId 只来自登录会话。 */
    Optional<StockAlertSubscriptionEntity> findByUserIdAndBookId(String userId, String bookId);

    /** 到货触发时只查该书尚未通知过的订阅行（notified_at IS NULL），按创建先后稳定处理。 */
    List<StockAlertSubscriptionEntity> findByBookIdAndNotifiedAtIsNullOrderByCreatedAtAscIdAsc(String bookId);
}
