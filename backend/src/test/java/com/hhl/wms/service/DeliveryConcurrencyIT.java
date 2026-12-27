package com.hhl.wms.service;

import static com.hhl.wms.service.OrderTestData.code;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hhl.wms.TestcontainersConfiguration;
import com.hhl.wms.batch.TriggerType;
import com.hhl.wms.common.BusinessException;
import com.hhl.wms.common.ErrorCode;
import com.hhl.wms.dto.order.DeliveryRequest;
import com.hhl.wms.dto.order.DeliveryResponse;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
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
 * Xác nhận giao chạy song song với nhau và với batch (CC-04, CC-06, thiết kế 2.7.11). CC-03 nằm ở
 * {@code DispatchConcurrencyIT}; CC-05 thuộc BATCH-02 (5.10).
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Timeout(60) // deadlock hay chờ vô hạn thì test đỏ, không treo CI
class DeliveryConcurrencyIT {

    private static final DeliveryRequest SUCCESS =
            new DeliveryRequest(DeliveryRequest.SUCCESS, null);
    private static final DeliveryRequest FAILED =
            new DeliveryRequest(DeliveryRequest.FAILED, "LD1");

    @Autowired DeliveryService service;
    @Autowired DispatchService dispatch;
    @Autowired WarehouseCapacityService capacity;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate jdbc;
    @Autowired Clock clock;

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

    /** CC-06: 8 người cùng xác nhận thành công 1 đơn, chỉ 1 người được, kho chỉ +1 chỗ. */
    @Test
    void onlyOneOfManySimultaneousSuccessesWins() throws Exception {
        data.storedOrderAt("K-MD", 1, 0);
        data.storedOrderAt("K-MD", 2, 0); // còn 1 đơn khác để cộng thừa thì thấy ngay
        CyclicBarrier start = new CyclicBarrier(8);
        List<Future<DeliveryResponse>> attempts = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            String user = "user" + i;
            attempts.add(
                    pool.submit(() -> {
                        start.await();
                        return service.confirm(code(1), SUCCESS, user);
                    }));
        }

        int succeeded = 0;
        for (Future<DeliveryResponse> attempt : attempts) {
            try {
                attempt.get();
                succeeded++;
            } catch (ExecutionException e) {
                assertInvalidStatus(e.getCause());
            }
        }

        assertThat(succeeded).isEqualTo(1);
        assertThat(data.histories(1)).hasSize(1);
        data.assertCapacityReconciles();
    }

    /**
     * CC-06, xác định: người thứ hai gửi khi người đầu chưa commit. Lúc gửi thì trạng thái trong DB
     * vẫn là 1, nên chỉ đúng khi trạng thái được đọc sau khi có khóa.
     */
    @Test
    void secondUserWaitsThenSeesTheNewStatus() throws Exception {
        data.storedOrderAt("K-MD", 1, 0);
        Future<DeliveryResponse> first;
        Future<DeliveryResponse> second;
        try (HeldLock held = HeldLock.warehouse(jdbc, "K-MD")) {
            first = pool.submit(() -> service.confirm(code(1), SUCCESS, "user01"));
            data.awaitBlockedSessions(1); // đã khóa đơn, đang chờ khóa kho
            second = pool.submit(() -> service.confirm(code(1), FAILED, "user02"));
            data.awaitBlockedSessions(2);
        }

        assertThat(first.get().status()).isEqualTo(2);
        assertThatThrownBy(second::get).satisfies(e -> assertInvalidStatus(e.getCause()));
        assertThat(data.order(1)).containsEntry("status", 2).containsEntry("fail_count", 0);
        assertThat(data.histories(1)).hasSize(1);
        data.assertCapacityReconciles();
    }

    /** CC-04: BATCH-02 đang hoàn đúng đơn đó → chờ, rồi SYSS-1101; chỗ kho chỉ được trả 1 lần. */
    @Test
    void orderBeingReturnedIsRejectedAfterWaiting() throws Exception {
        long orderId = data.storedOrderAt("K-MD", 1, 3);
        data.storedOrderAt("K-MD", 2, 0);
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        // Mô phỏng T1 của BATCH-02 (5.10): khóa đơn, chuyển sang 4, trả chỗ kho.
        Future<?> returnBatch =
                pool.submit(() ->
                        tx.executeWithoutResult(s -> {
                            OffsetDateTime now = OffsetDateTime.now(clock);
                            jdbc.queryForList(
                                    "SELECT id FROM orders WHERE id = ? FOR UPDATE", orderId);
                            jdbc.update("UPDATE orders SET status = 4 WHERE id = ?", orderId);
                            capacity.release(data.warehouseId("K-MD"), 1, now);
                            locked.countDown();
                            await(commit);
                        }));
        await(locked);
        Future<DeliveryResponse> delivery =
                pool.submit(() -> service.confirm(code(1), SUCCESS, "user01"));
        data.awaitBlockedSessions(1);

        commit.countDown();

        returnBatch.get();
        assertThatThrownBy(delivery::get).satisfies(e -> assertInvalidStatus(e.getCause()));
        assertThat(data.order(1)).containsEntry("status", 4);
        data.assertCapacityReconciles();
    }

    /**
     * I-5: 2 đơn cùng kho đều đã ghi lịch sử (khóa ngoại giữ KEY SHARE trên dòng kho) rồi cùng chờ
     * khóa kho. Nếu khóa kho bằng {@code FOR UPDATE} thì đây là deadlock chắc chắn.
     */
    @Test
    void twoDeliveriesFromTheSameWarehouseDoNotDeadlock() throws Exception {
        data.storedOrderAt("K-MD", 1, 0);
        data.storedOrderAt("K-MD", 2, 1);
        List<Future<DeliveryResponse>> deliveries = new ArrayList<>();
        try (HeldLock held = HeldLock.warehouse(jdbc, "K-MD")) {
            for (int n = 1; n <= 2; n++) {
                String orderCode = code(n);
                deliveries.add(pool.submit(() -> service.confirm(orderCode, SUCCESS, "user01")));
            }
            data.awaitBlockedSessions(2);
        }

        for (Future<DeliveryResponse> d : deliveries) {
            assertThat(d.get().status()).isEqualTo(2);
        }
        data.assertCapacityReconciles();
    }

    /**
     * Phải chờ khóa đơn thì giờ giao là lúc có khóa, không phải lúc gửi. Nếu lấy giờ trước khi chờ,
     * lần giao này sẽ mang giờ sớm hơn lần vừa được ghi trước nó và lịch sử bị đảo thứ tự.
     */
    @Test
    void deliveryTimeIsTakenAfterTheOrderLock() throws Exception {
        data.storedOrderAt("K-MD", 1, 1);
        Future<DeliveryResponse> waiting;
        OffsetDateTime beforeRelease;
        try (HeldLock held =
                HeldLock.acquire(
                        jdbc, "SELECT 1 FROM orders WHERE order_code = ? FOR UPDATE", code(1))) {
            waiting = pool.submit(() -> service.confirm(code(1), FAILED, "user01"));
            data.awaitBlockedSessions(1);
            beforeRelease = OffsetDateTime.now(clock);
        }

        assertThat(waiting.get().deliveredAt()).isAfterOrEqualTo(beforeRelease);
    }

    /** I-2, I-4, I-5: giao 200 đơn trên 8 luồng trong lúc điều phối chạy liên tục vào cùng kho. */
    @Test
    void deliveriesMixedWithDispatchKeepCapacityExact() throws Exception {
        for (int n = 1; n <= 200; n++) {
            data.storedOrderAt(n % 2 == 0 ? "K-TTT" : "K-MD", n, 0);
            data.newOrderAt(n % 2 == 0 ? "K-TTT" : "K-MD", 1000 + n);
        }
        List<Future<?>> work = new ArrayList<>();
        for (int n = 1; n <= 200; n++) {
            String orderCode = code(n);
            DeliveryRequest req = n % 4 == 0 ? FAILED : SUCCESS;
            work.add(pool.submit(() -> service.confirm(orderCode, req, "user01")));
            if (n % 40 == 0) {
                work.add(pool.submit(() -> dispatch.run(TriggerType.SCHEDULE, "system")));
            }
        }
        for (Future<?> w : work) {
            w.get(); // có deadlock thì PostgreSQL hủy 1 bên và lỗi hiện ở đây
        }

        assertThat(data.countByStatus(2)).isEqualTo(150);
        assertThat(data.countByStatus(3)).isEqualTo(50);
        assertThat(data.countByStatus(1)).isPositive();
        data.assertCapacityReconciles();
    }

    private static void assertInvalidStatus(Throwable e) {
        assertThat(e)
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        b -> assertThat(b.getErrorCode()).isEqualTo(ErrorCode.SYSS_1101));
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(30, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
