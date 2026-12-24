package com.hhl.wms.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.hhl.wms.TestcontainersConfiguration;
import com.hhl.wms.batch.TriggerType;
import com.hhl.wms.common.HistoryEntry;
import com.hhl.wms.common.OrderHistoryWriter;
import com.hhl.wms.dto.dispatch.DispatchResult;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Điều phối chạy song song với lượt khác và với thao tác trả chỗ kho (CC-01, CC-03, thiết kế
 * 2.8.5). Xác nhận giao (5.8) và hoàn hàng (5.10) chưa có, nên phần khóa của chúng được mô phỏng
 * bằng chính các thành phần dùng chung {@link OrderHistoryWriter}, {@link
 * WarehouseCapacityService}.
 *
 * <p>Thứ tự xen kẽ được điều khiển bằng latch và {@code pg_locks}, không dùng sleep cố định.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Timeout(60) // deadlock hay chờ vô hạn thì test đỏ, không treo CI
class DispatchConcurrencyIT {

    @Autowired DispatchService service;
    @Autowired WarehouseCapacityService capacity;
    @Autowired OrderHistoryWriter history;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate jdbc;

    private final ExecutorService pool = Executors.newFixedThreadPool(8);
    private DispatchTestData data;

    @BeforeEach
    void setUp() {
        data = new DispatchTestData(jdbc);
        data.reset();
    }

    @AfterEach
    void cleanUp() {
        pool.shutdownNow();
        data.reset();
    }

    /** I-2, I-6: 8 lượt bấm cùng lúc, mỗi đơn chỉ được xếp 1 lần, số chỗ trừ đúng số đơn. */
    @Test
    void simultaneousRunsNeverAssignAnOrderTwice() throws Exception {
        for (int n = 1; n <= 250; n++) {
            data.newOrderAt(n % 2 == 0 ? "K-TTT" : "K-MD", n);
        }
        CyclicBarrier start = new CyclicBarrier(8);
        List<Future<Optional<DispatchResult>>> runs = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            String user = "user" + i;
            runs.add(
                    pool.submit(() -> {
                        start.await();
                        return service.run(TriggerType.MANUAL, user);
                    }));
        }

        int assigned = 0;
        int skippedRuns = 0;
        for (Future<Optional<DispatchResult>> run : runs) {
            Optional<DispatchResult> result = run.get();
            assigned += result.map(DispatchResult::assignedCount).orElse(0);
            skippedRuns += result.isEmpty() ? 1 : 0;
        }

        assertThat(assigned).isPositive().isEqualTo(data.countByStatus(1));
        assertThat(data.batchLogs()).hasSize(8);
        assertThat(data.batchLogs())
                .filteredOn(r -> "SKIPPED".equals(r.get("status")))
                .hasSize(skippedRuns);
        data.assertOneStoredHistoryPerStoredOrder();
        data.assertCapacityReconciles();
    }

    /**
     * CC-01, xác định: lượt 1 đang dừng giữa chừng (chờ dòng kho) thì lượt 2 bị SKIPPED ngay, không
     * chờ; và lượt 1 nhìn thấy được trong batch_log dưới dạng RUNNING.
     */
    @Test
    void secondRunIsSkippedWhileFirstIsInProgress() throws Exception {
        data.newOrderAt("K-MD", 1);
        CountDownLatch release = new CountDownLatch(1);
        Future<?> holder = holdWarehouse("K-MD", release);
        Future<Optional<DispatchResult>> first =
                pool.submit(() -> service.run(TriggerType.SCHEDULE, "system"));
        awaitBlockedSession();

        assertThat(service.run(TriggerType.MANUAL, "user01")).isEmpty();
        assertThat(data.batchLogs())
                .extracting(r -> r.get("status"))
                .containsExactly("RUNNING", "SKIPPED");

        release.countDown();
        holder.get();
        assertThat(first.get()).isPresent();
        assertThat(data.batchLogs())
                .extracting(r -> r.get("status"))
                .containsExactly("SUCCESS", "SKIPPED");
    }

    /** CC-03, I-4: +1 chỗ commit xen giữa lúc lượt đã đọc số chỗ và lúc trừ, không được mất. */
    @Test
    void slotReleasedDuringRunIsNotLost() throws Exception {
        long md = data.warehouseId("K-MD");
        // Kho đang có 5 chỗ bị chiếm; giao thành công 1 đơn trả lại 1 chỗ.
        jdbc.update("UPDATE warehouse SET available = available - 5 WHERE id = ?", md);
        int before = data.available("K-MD");
        for (int n = 1; n <= 3; n++) {
            data.newOrderAt("K-MD", n);
        }
        CountDownLatch commit = new CountDownLatch(1);
        CountDownLatch released = new CountDownLatch(1);
        Future<?> delivery =
                pool.submit(() ->
                        tx.executeWithoutResult(s -> {
                            capacity.release(md, 1, OffsetDateTime.now());
                            released.countDown();
                            await(commit);
                        }));
        await(released);
        Future<Optional<DispatchResult>> run =
                pool.submit(() -> service.run(TriggerType.SCHEDULE, "system"));
        awaitBlockedSession(); // lượt điều phối đã đọc số chỗ cũ và đang chờ khóa kho

        commit.countDown();
        delivery.get();

        assertThat(run.get().orElseThrow().assignedCount()).isEqualTo(3);
        assertThat(data.available("K-MD")).isEqualTo(before - 3 + 1);
    }

    /**
     * I-5 với BATCH-02: bên hoàn hàng khóa kho theo id tăng dần (kho nhỏ trước), còn điều phối gán
     * kho theo thứ tự đơn (kho lớn trước). Khóa ngoại làm điều phối chạm dòng kho ngay lúc gán, nên
     * với {@code FOR UPDATE} hai bên chờ chéo nhau và PostgreSQL hủy một bên.
     */
    @Test
    void noDeadlockWithReturnBatchLockingWarehousesInIdOrder() throws Exception {
        String low =
                jdbc.queryForObject("SELECT code FROM warehouse ORDER BY id LIMIT 1", String.class);
        String high =
                jdbc.queryForObject(
                        "SELECT code FROM warehouse ORDER BY id DESC LIMIT 1", String.class);
        data.newOrderAt(high, 1);
        data.newOrderAt(low, 2);
        jdbc.update(
                "UPDATE warehouse SET available = available - 1 WHERE code IN (?, ?)", low, high);
        CountDownLatch next = new CountDownLatch(1);
        CountDownLatch lowLocked = new CountDownLatch(1);
        Future<?> returnBatch =
                pool.submit(() ->
                        tx.executeWithoutResult(s -> {
                            capacity.release(data.warehouseId(low), 1, OffsetDateTime.now());
                            lowLocked.countDown();
                            await(next);
                            capacity.release(data.warehouseId(high), 1, OffsetDateTime.now());
                        }));
        await(lowLocked);
        Future<Optional<DispatchResult>> run =
                pool.submit(() -> service.run(TriggerType.SCHEDULE, "system"));
        awaitBlockedSession();

        next.countDown();

        returnBatch.get();
        assertThat(run.get().orElseThrow().assignedCount()).isEqualTo(2);
        data.assertCapacityReconciles();
    }

    /**
     * I-5 với xác nhận giao: 2 transaction cùng ghi lịch sử của 1 kho (mỗi bên giữ KEY SHARE trên
     * dòng kho do khóa ngoại) rồi cùng trả chỗ. Với {@code FOR UPDATE} đây là deadlock chắc chắn.
     */
    @Test
    void noDeadlockWhenTwoDeliveriesReleaseTheSameWarehouse() throws Exception {
        long md = data.warehouseId("K-MD");
        jdbc.update("UPDATE warehouse SET available = available - 2 WHERE id = ?", md);
        long[] orders = {data.newOrderAt("K-MD", 1), data.newOrderAt("K-MD", 2)};
        CyclicBarrier bothWroteHistory = new CyclicBarrier(2);
        List<Future<?>> deliveries = new ArrayList<>();
        for (long orderId : orders) {
            deliveries.add(
                    pool.submit(() ->
                            tx.executeWithoutResult(s -> {
                                OffsetDateTime now = OffsetDateTime.now();
                                history.write(HistoryEntry.delivered(orderId, md, "user01", now));
                                await(bothWroteHistory);
                                capacity.release(md, 1, now);
                            })));
        }
        for (Future<?> d : deliveries) {
            d.get();
        }

        assertThat(data.available("K-MD")).isEqualTo(180);
    }

    /** Transaction giữ khóa dòng kho cho đến khi {@code release} được mở. */
    private Future<?> holdWarehouse(String code, CountDownLatch release) {
        CountDownLatch locked = new CountDownLatch(1);
        Future<?> holder =
                pool.submit(() ->
                        tx.executeWithoutResult(s -> {
                            jdbc.queryForList(
                                    "SELECT 1 FROM warehouse WHERE code = ? FOR NO KEY UPDATE",
                                    code);
                            locked.countDown();
                            await(release);
                        }));
        await(locked);
        return holder;
    }

    /** Chờ đến khi có 1 session thật sự đang bị chặn bởi khóa trong DB. */
    private void awaitBlockedSession() throws InterruptedException {
        while (jdbc.queryForObject("SELECT count(*) FROM pg_locks WHERE NOT granted", Integer.class)
                == 0) {
            TimeUnit.MILLISECONDS.sleep(10);
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(30, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void await(CyclicBarrier barrier) {
        try {
            barrier.await(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
