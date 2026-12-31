package com.hhl.wms.service;

import static com.hhl.wms.service.OrderTestData.code;
import static org.assertj.core.api.Assertions.assertThat;

import com.hhl.wms.TestcontainersConfiguration;
import com.hhl.wms.batch.TriggerType;
import com.hhl.wms.dto.dispatch.DispatchResult;
import com.hhl.wms.dto.order.DeliveryRequest;
import com.hhl.wms.service.ReturnService.ReturnResult;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * Điều phối chạy song song với lượt khác và với thao tác trả chỗ kho (CC-01, CC-03, thiết kế
 * 2.8.5).
 *
 * <p>Thứ tự xen kẽ được điều khiển bằng {@link HeldLock} và {@code pg_locks}, không dùng sleep cố
 * định.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Timeout(60) // deadlock hay chờ vô hạn thì test đỏ, không treo CI
class DispatchConcurrencyIT {

    private static final DeliveryRequest SUCCESS =
            new DeliveryRequest(DeliveryRequest.SUCCESS, null);

    @Autowired DispatchService service;
    @Autowired DeliveryService delivery;
    @Autowired ReturnService returns;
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
        data.storedOrderAt(low, 3, 3);
        data.storedOrderAt(high, 4, 3);
        Future<Optional<ReturnResult>> returnRun;
        Future<Optional<DispatchResult>> run;
        try (HeldLock held = HeldLock.warehouse(jdbc, high)) {
            returnRun = pool.submit(() -> returns.run(TriggerType.SCHEDULE, "system"));
            data.awaitBlockedSessions(1); // hoàn hàng đã khóa kho low, đang chờ kho high
            run = pool.submit(() -> service.run(TriggerType.SCHEDULE, "system"));
            data.awaitBlockedSessions(2); // điều phối đã gán cả 2 kho, đang chờ kho low
        }

        assertThat(returnRun.get().orElseThrow().returned()).isEqualTo(2);
        assertThat(run.get().orElseThrow().assignedCount()).isEqualTo(2);
        data.assertCapacityReconciles();
    }
}
