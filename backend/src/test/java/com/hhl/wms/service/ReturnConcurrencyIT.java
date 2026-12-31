package com.hhl.wms.service;

import static com.hhl.wms.service.OrderTestData.code;
import static org.assertj.core.api.Assertions.assertThat;

import com.hhl.wms.TestcontainersConfiguration;
import com.hhl.wms.batch.TriggerType;
import com.hhl.wms.common.BusinessException;
import com.hhl.wms.dto.order.DeliveryRequest;
import com.hhl.wms.service.ReturnService.ReturnResult;
import com.icegreen.greenmail.junit5.GreenMailExtension;
import com.icegreen.greenmail.util.ServerSetupTest;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * Hoàn hàng chạy song song với lượt khác, với xác nhận giao và điều phối (B2-06, CC-05). Chiều
 * ngược lại: CC-04 ở {@code DeliveryConcurrencyIT}, khóa kho chéo ở {@code DispatchConcurrencyIT}.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Timeout(60) // deadlock hay chờ vô hạn thì test đỏ, không treo CI
class ReturnConcurrencyIT {

    private static final DeliveryRequest SUCCESS =
            new DeliveryRequest(DeliveryRequest.SUCCESS, null);

    @RegisterExtension
    static final GreenMailExtension SMTP = new GreenMailExtension(ServerSetupTest.SMTP);

    @Autowired ReturnService service;
    @Autowired DeliveryService delivery;
    @Autowired DispatchService dispatch;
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

    /** B2-06: lượt 1 đang dừng giữa chừng (chờ dòng kho) thì lượt 2 bị SKIPPED ngay, không chờ. */
    @Test
    void secondRunIsSkippedWhileFirstIsInProgress() throws Exception {
        data.storedOrderAt("K-MD", 1, 3);
        Future<Optional<ReturnResult>> first;
        try (HeldLock held = HeldLock.warehouse(jdbc, "K-MD")) {
            first = pool.submit(this::run);
            data.awaitBlockedSessions(1);

            assertThat(run()).isEmpty();
            assertThat(SMTP.getReceivedMessages()).isEmpty(); // chưa commit thì chưa có mail
        }

        assertThat(first.get()).isPresent();
        assertThat(data.batchLogs())
                .extracting(r -> r.get("status"))
                .containsExactly("SUCCESS", "SKIPPED");
        assertThat(SMTP.getReceivedMessages()).hasSize(2);
    }

    /**
     * CC-05: đơn đang được xác nhận giao thành công thì bỏ qua, không chờ và không hoàn nhầm; đơn
     * khác vẫn hoàn bình thường.
     */
    @Test
    void orderBeingDeliveredIsSkipped() throws Exception {
        data.storedOrderAt("K-MD", 1, 3);
        data.storedOrderAt("K-SS", 2, 3);
        Future<?> delivered;
        try (HeldLock held = HeldLock.warehouse(jdbc, "K-MD")) {
            delivered = pool.submit(() -> delivery.confirm(code(1), SUCCESS, "user01"));
            data.awaitBlockedSessions(1); // đã khóa đơn 1, đang chờ khóa kho

            assertThat(run().orElseThrow().returned()).isEqualTo(1);
        }

        delivered.get();
        assertThat(run().orElseThrow().returned()).isZero();
        assertThat(data.order(1)).containsEntry("status", 2);
        assertThat(data.order(2)).containsEntry("status", 4);
        data.assertCapacityReconciles();
    }

    /** CC-05: đơn bị bỏ qua mà vẫn đủ điều kiện thì lượt sau hoàn. */
    @Test
    void skippedOrderIsReturnedByNextRun() throws Exception {
        data.storedOrderAt("K-MD", 1, 3);
        try (HeldLock held =
                HeldLock.acquire(
                        jdbc, "SELECT 1 FROM orders WHERE order_code = ? FOR UPDATE", code(1))) {
            assertThat(run().orElseThrow().returned()).isZero();
        }

        assertThat(run().orElseThrow().returned()).isEqualTo(1);
    }

    /**
     * I-2, I-4, I-5: hoàn hàng, giao hàng và điều phối cùng chạy trên 2 kho. Mỗi đơn chỉ có 1 kết
     * cục, kho khớp từng chỗ, và mỗi đơn hoàn có đúng 2 mail.
     */
    @Test
    void mixedWithDeliveriesAndDispatchKeepsEverythingExact() throws Exception {
        for (int n = 1; n <= 200; n++) {
            data.storedOrderAt(n % 2 == 0 ? "K-TTT" : "K-SS", n, 3);
            data.newOrderAt(n % 2 == 0 ? "K-TTT" : "K-SS", 1000 + n);
        }
        List<Future<Boolean>> deliveries = new ArrayList<>();
        List<Future<?>> batches = new ArrayList<>();
        for (int n = 200; n > 0; n--) { // ngược chiều batch để 2 bên gặp nhau ở giữa
            String orderCode = code(n);
            deliveries.add(pool.submit(() -> deliver(orderCode)));
            if (n % 40 == 0) {
                batches.add(pool.submit(this::run));
                batches.add(pool.submit(() -> dispatch.run(TriggerType.SCHEDULE, "system")));
            }
        }
        for (Future<?> batch : batches) {
            batch.get(); // có deadlock thì PostgreSQL hủy 1 bên và lỗi hiện ở đây
        }
        int delivered = 0;
        for (Future<Boolean> d : deliveries) {
            delivered += d.get() ? 1 : 0;
        }

        while (run().orElseThrow().returned() > 0) {} // hoàn nốt đơn còn lại

        assertThat(delivered).isBetween(1, 199); // cả 2 bên đều có phần, test mới có nghĩa
        assertThat(data.countByStatus(2)).isEqualTo(delivered);
        assertThat(data.countByStatus(4)).isEqualTo(200 - delivered);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM order_history WHERE status IN (2, 4)",
                                Integer.class))
                .isEqualTo(200);
        assertThat(SMTP.getReceivedMessages()).hasSize(2 * (200 - delivered));
        data.assertCapacityReconciles();
    }

    private Optional<ReturnResult> run() {
        return service.run(TriggerType.SCHEDULE, "system");
    }

    /** false nếu đơn đã được hoàn trước (SYSS-1101). */
    private boolean deliver(String orderCode) {
        try {
            delivery.confirm(orderCode, SUCCESS, "user01");
            return true;
        } catch (BusinessException e) {
            return false;
        }
    }
}
