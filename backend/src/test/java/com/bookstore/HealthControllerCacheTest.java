package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bookstore.common.ApiResponse;
import com.bookstore.controller.HealthController;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * 健康探针缓存测试：TTL 内只探库一次、过期重探、失败也缓存且过期恢复、
 * TTL=0 每次真探、配置钳制、并发单飞、503 契约不泄露连接信息。
 */
class HealthControllerCacheTest {

    private static final class MutableClock extends Clock {
        private long millis;

        MutableClock(long startMillis) {
            this.millis = startMillis;
        }

        void advanceMillis(long delta) {
            millis += delta;
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("Asia/Shanghai");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis);
        }

        @Override
        public long millis() {
            return millis;
        }
    }

    /** 计数型假 DataSource：可切换失败、模拟慢探库，记录借连接次数与语句超时。 */
    private static final class FakeDataSource {
        final AtomicInteger borrowCount = new AtomicInteger();
        final AtomicInteger queryTimeoutSeconds = new AtomicInteger(-1);
        volatile boolean failing;
        volatile long probeDelayMillis;

        DataSource asDataSource() {
            return (DataSource) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{DataSource.class}, (proxy, method, args) -> {
                        if ("getConnection".equals(method.getName())) {
                            borrowCount.incrementAndGet();
                            if (probeDelayMillis > 0) {
                                Thread.sleep(probeDelayMillis);
                            }
                            if (failing) {
                                throw new SQLException(
                                        "jdbc:mysql://secret-host:3306/bookstore user=root denied");
                            }
                            return fakeConnection();
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });
        }

        private Connection fakeConnection() {
            return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                        if ("createStatement".equals(method.getName())) {
                            return fakeStatement();
                        }
                        if ("close".equals(method.getName())) {
                            return null;
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });
        }

        private Statement fakeStatement() {
            return (Statement) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{Statement.class}, (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "setQueryTimeout" -> {
                                queryTimeoutSeconds.set((Integer) args[0]);
                                return null;
                            }
                            case "executeQuery" -> {
                                return fakeResultSet();
                            }
                            case "close" -> {
                                return null;
                            }
                            default -> throw new UnsupportedOperationException(method.getName());
                        }
                    });
        }

        private ResultSet fakeResultSet() {
            return (ResultSet) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{ResultSet.class}, (proxy, method, args) -> {
                        if ("next".equals(method.getName())) {
                            return true;
                        }
                        if ("close".equals(method.getName())) {
                            return null;
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });
        }
    }

    private HealthController controller(FakeDataSource fake, long cacheSeconds, MutableClock clock) {
        return new HealthController(fake.asDataSource(), "bookstore-backend", cacheSeconds, clock);
    }

    @Test
    void withinTtlProbesDatabaseOnlyOnce() {
        FakeDataSource fake = new FakeDataSource();
        MutableClock clock = new MutableClock(1_000_000L);
        HealthController controller = controller(fake, 2, clock);
        for (int i = 0; i < 5; i++) {
            ResponseEntity<ApiResponse<HealthController.HealthData>> response = controller.health();
            assertEquals(HttpStatus.OK, response.getStatusCode());
            assertEquals("UP", response.getBody().data().status());
            assertEquals("UP", response.getBody().data().database());
            clock.advanceMillis(300);
        }
        assertEquals(1, fake.borrowCount.get());
        assertEquals(2, fake.queryTimeoutSeconds.get());
    }

    @Test
    void afterTtlExpiresProbesAgain() {
        FakeDataSource fake = new FakeDataSource();
        MutableClock clock = new MutableClock(1_000_000L);
        HealthController controller = controller(fake, 2, clock);
        controller.health();
        clock.advanceMillis(1_999);
        controller.health();
        assertEquals(1, fake.borrowCount.get());
        clock.advanceMillis(1);
        controller.health();
        assertEquals(2, fake.borrowCount.get());
    }

    @Test
    void failureIsCachedAndRecoversAfterTtl() {
        FakeDataSource fake = new FakeDataSource();
        fake.failing = true;
        MutableClock clock = new MutableClock(1_000_000L);
        HealthController controller = controller(fake, 2, clock);
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, controller.health().getStatusCode());
        // 库恢复了但 TTL 未过：仍返回缓存的失败，不反复借连接
        fake.failing = false;
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, controller.health().getStatusCode());
        assertEquals(1, fake.borrowCount.get());
        clock.advanceMillis(2_000);
        assertEquals(HttpStatus.OK, controller.health().getStatusCode());
        assertEquals(2, fake.borrowCount.get());
    }

    @Test
    void zeroTtlProbesEveryTime() {
        FakeDataSource fake = new FakeDataSource();
        MutableClock clock = new MutableClock(1_000_000L);
        HealthController controller = controller(fake, 0, clock);
        controller.health();
        controller.health();
        controller.health();
        assertEquals(3, fake.borrowCount.get());
    }

    @Test
    void cacheSecondsClampedToZeroToSixty() {
        FakeDataSource fake = new FakeDataSource();
        MutableClock clock = new MutableClock(1_000_000L);
        // 负数钳为 0：每次真探
        HealthController negative = controller(fake, -5, clock);
        negative.health();
        negative.health();
        assertEquals(2, fake.borrowCount.get());
        // 超 60 钳为 60：59 秒内仍命中缓存，61 秒后重探
        HealthController huge = controller(fake, 3600, clock);
        huge.health();
        clock.advanceMillis(59_000);
        huge.health();
        assertEquals(3, fake.borrowCount.get());
        clock.advanceMillis(2_000);
        huge.health();
        assertEquals(4, fake.borrowCount.get());
    }

    @Test
    void concurrentProbesAreSingleFlight() throws Exception {
        FakeDataSource fake = new FakeDataSource();
        fake.probeDelayMillis = 200;
        MutableClock clock = new MutableClock(1_000_000L);
        HealthController controller = controller(fake, 2, clock);
        int threads = 8;
        CountDownLatch start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(threads);
        try {
            var futures = new java.util.ArrayList<java.util.concurrent.Future<?>>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return controller.health().getStatusCode();
                }));
            }
            start.countDown();
            for (var future : futures) {
                assertEquals(HttpStatus.OK, future.get(10, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, fake.borrowCount.get());
    }

    @Test
    void failureResponseKeepsContractWithoutLeakingConnectionInfo() {
        FakeDataSource fake = new FakeDataSource();
        fake.failing = true;
        MutableClock clock = new MutableClock(1_000_000L);
        HealthController controller = controller(fake, 2, clock);
        ResponseEntity<ApiResponse<HealthController.HealthData>> response = controller.health();
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        assertEquals(503, response.getBody().code());
        assertTrue(response.getBody().message().contains("数据库暂时连不上"));
        assertFalse(response.getBody().message().contains("secret-host"));
        assertFalse(response.getBody().message().contains("root"));
    }
}
