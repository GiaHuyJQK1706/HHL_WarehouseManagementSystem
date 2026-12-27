package com.hhl.wms.service;

import static com.hhl.wms.service.OrderTestData.code;
import static org.assertj.core.api.Assertions.assertThat;

import com.hhl.wms.TestcontainersConfiguration;
import com.hhl.wms.batch.TriggerType;
import com.hhl.wms.dto.dispatch.DispatchResult;
import com.hhl.wms.dto.order.DeliveryRequest;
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
 * 2.8.5). Hoàn hàng (5.10) chưa có nên phần khóa của nó được mô phỏng bằng chính {@link
 * WarehouseCapacityService}.
 *
 * <p>Thứ tự xen kẽ được điều khiển bằng {@link HeldLock}, latch và {@code pg_locks}, không dùng
 * sleep cố định.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Timeout(60) // deadlock hay chờ vô hạn thì test đỏ, không treo CI
class DispatchConcurrencyIT {

    private static final DeliveryRequest SUCCESS =
            new DeliveryRequest(DeliveryRequest.SUCCESS, null);

    @Autowired DispatchService service;
    @Autowired WarehouseCapacityService capacity;
    @Autowired DeliveryService delivery;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate jdbc;

    private final ExecutorService pool = Executors.newFixedThreadPool(8);
    private OrderTestData data;

    @BeforeEach
    void setUp() {
        data = new OrderTestData(jdbc);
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
        Future<Optional<DispatchResult>> first;
        try (HeldLock held = HeldLock.warehouse(jdbc, "K-MD")) {
            first = pool.submit(() -> service.run(TriggerType.SCHEDULE, "system"));
            data.awaitBlockedSessions(1);

            assertThat(service.run(TriggerType.MANUAL, "user01")).isEmpty();
            assertThat(data.batchLogs())
                    .extracting(r -> r.get("status"))
                    .containsExactly("RUNNING", "SKIPPED");
        }

        assertThat(first.get()).isPresent();
        assertThat(data.batchLogs())
                .extracting(r -> r.get("status"))
                .containsExactly("SUCCESS", "SKIPPED");
    }

    /**
     * CC-03, I-4: giao thành công trả 1 chỗ xen giữa lúc lượt đã đọc số chỗ và lúc trừ, lượt trả đó
     * không được mất.
     */
    @Test
    void slotReleasedDuringRunIsNotLost() throws Exception {
        data.storedOrderAt("K-MD", 1, 0);
        for (int n = 2; n <= 4; n++) {
            data.newOrderAt("K-MD", n);
        }
        int before = data.available("K-MD");
        Future<?> delivered;
        Future<Optional<DispatchResult>> run;
        try (HeldLock held = HeldLock.warehouse(jdbc, "K-MD")) {
            // Xếp hàng chờ khóa kho trước nên cũng commit trước lượt điều phối.
            delivered = pool.submit(() -> delivery.confirm(code(1), SUCCESS, "user01"));
            data.awaitBlockedSessions(1);
            run = pool.submit(() -> service.run(TriggerType.SCHEDULE, "system"));
            data.awaitBlockedSessions(2); // lượt điều phối đã đọc số chỗ cũ, đang chờ khóa kho
        }

        delivered.get();
        assertThat(run.get().orElseThrow().assignedCount()).isEqualTo(3);
        assertThat(data.available("K-MD")).isEqualTo(before - 3 + 1);
        data.assertCapacityReconciles();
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
        data.awaitBlockedSessions(1);

        next.countDown();

        returnBatch.get();
        assertThat(run.get().orElseThrow().assignedCount()).isEqualTo(2);
        data.assertCapacityReconciles();
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(30, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
