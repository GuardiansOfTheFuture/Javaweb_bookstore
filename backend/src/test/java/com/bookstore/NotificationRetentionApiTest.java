package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bookstore.domain.NotificationType;
import com.bookstore.domain.UserNotificationEntity;
import com.bookstore.repository.UserNotificationRepository;
import com.bookstore.service.NotificationService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * 已读站内通知 180 天保留期机会式清理测试（真实 H2）：发新通知成功后删除接收人自己
 * coalesce(readAt, createdAt) 严格早于 now-180 天的已读行，未读与他人行绝不删。
 * 不测恰好 180 天边界（种子时间与服务 now 之间存在时钟竞态，口径为严格小于）。
 * 自建随机 userId 隔离数据，用例后按 userId 清理，不影响其他测试类。
 */
@SpringBootTest
@ActiveProfiles("h2")
class NotificationRetentionApiTest {

    @Autowired UserNotificationRepository notificationRepository;
    @Autowired NotificationService notificationService;
    @Autowired Clock clock;

    private final String userId = "retention-" + UUID.randomUUID().toString().substring(0, 8);
    private final String otherUserId = "retention-other-" + UUID.randomUUID().toString().substring(0, 8);

    @AfterEach
    void cleanup() {
        notificationRepository.findAll().stream()
                .filter(row -> userId.equals(row.getUserId()) || otherUserId.equals(row.getUserId()))
                .forEach(notificationRepository::delete);
    }

    private UserNotificationEntity seed(String owner, boolean read, long createdDaysAgo, Long readDaysAgo) {
        UserNotificationEntity row = new UserNotificationEntity();
        row.setId(UUID.randomUUID().toString());
        row.setUserId(owner);
        row.setType(NotificationType.ORDER_CREATED.name());
        row.setTitle("保留期测试通知");
        row.setContent("保留期测试正文");
        row.setIsRead(read);
        row.setCreatedAt(LocalDateTime.now(clock).minusDays(createdDaysAgo));
        row.setReadAt(readDaysAgo == null ? null : LocalDateTime.now(clock).minusDays(readDaysAgo));
        return notificationRepository.save(row);
    }

    private boolean exists(String id) {
        return notificationRepository.findById(id).isPresent();
    }

    @Test
    void sendOrderNotificationPurgesExpiredReadAndKeepsUnreadAndRecentRead() {
        UserNotificationEntity expiredRead = seed(userId, true, 200, 181L);
        UserNotificationEntity expiredReadNoReadAt = seed(userId, true, 190, null);
        UserNotificationEntity recentRead = seed(userId, true, 200, 179L);
        UserNotificationEntity oldUnread = seed(userId, false, 300, null);

        notificationService.sendOrderNotification(userId, NotificationType.ORDER_CREATED, "retention-order-1");

        assertFalse(exists(expiredRead.getId()), "已读超 180 天的行应被保留期清理删除");
        assertFalse(exists(expiredReadNoReadAt.getId()), "已读且 read_at 为空时按 created_at 判定，超期应删除");
        assertTrue(exists(recentRead.getId()), "179 天前已读的行在保留期内，绝不误删");
        assertTrue(exists(oldUnread.getId()), "未读行无论多旧都绝不删");
        long mine = notificationRepository.findAll().stream()
                .filter(row -> userId.equals(row.getUserId())).count();
        assertEquals(3, mine, "保留 2 条旧行 + 本次新通知 1 条");
    }

    @Test
    void cleanupOnlyTouchesRecipientsOwnRows() {
        UserNotificationEntity othersExpiredRead = seed(otherUserId, true, 200, 181L);
        UserNotificationEntity myExpiredRead = seed(userId, true, 200, 181L);

        notificationService.sendOrderNotification(userId, NotificationType.ORDER_SHIPPED, "retention-order-2");

        assertFalse(exists(myExpiredRead.getId()), "接收人自己的超期已读行应删除");
        assertTrue(exists(othersExpiredRead.getId()), "他人超期已读行不归本次清理管，绝不误删");
    }

    @Test
    void stockArrivedNotificationAlsoTriggersCleanup() {
        UserNotificationEntity expiredRead = seed(userId, true, 200, 181L);

        boolean sent = notificationService.sendStockArrivedNotification(userId, "三体");

        assertTrue(sent, "到货通知应写入成功");
        assertFalse(exists(expiredRead.getId()), "到货通知发送后同样机会式清理超期已读行");
    }
}
