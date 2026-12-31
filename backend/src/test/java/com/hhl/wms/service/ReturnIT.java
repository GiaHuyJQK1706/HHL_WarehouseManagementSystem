package com.hhl.wms.service;

import static com.hhl.wms.service.OrderTestData.code;
import static com.hhl.wms.service.OrderTestData.receiverEmail;
import static com.hhl.wms.service.OrderTestData.supplierEmail;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hhl.wms.TestcontainersConfiguration;
import com.hhl.wms.batch.TriggerType;
import com.hhl.wms.service.ReturnService.ReturnResult;
import com.hhl.wms.service.mail.ReturnMailSender.Summary;
import com.icegreen.greenmail.junit5.GreenMailExtension;
import com.icegreen.greenmail.util.ServerSetupTest;
import jakarta.mail.Message.RecipientType;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** BATCH-02 trên PostgreSQL và SMTP thật (test plan IT-B2; thiết kế 2.9.7). */
@SpringBootTest
@AutoConfigureMockMvc // không dùng MockMvc, chỉ để dùng chung context với các IT khác cho nhanh
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class ReturnIT {

    /** Cổng 3025, khớp {@code spring.mail.port} của profile test. */
    @RegisterExtension
    static final GreenMailExtension SMTP = new GreenMailExtension(ServerSetupTest.SMTP);

    @Autowired ReturnService service;
    @Autowired JdbcTemplate jdbc;

    private OrderTestData data;

    @BeforeEach
    void setUp() {
        data = new OrderTestData(jdbc);
        data.reset();
    }

    @AfterEach
    void cleanUp() {
        data.reset();
    }

    @Test
    void b2_01_returnsOrdersReleasesSlotsAndSendsMailsInOrder() throws Exception {
        // Chèn ngược để chắc chắn thứ tự lấy theo delivered_at, không theo id.
        data.storedOrderAt("K-TTT", 3, 5);
        data.storedOrderAt("K-MD", 2, 3);
        data.storedOrderAt("K-TTT", 1, 3);

        ReturnResult result = run();

        assertThat(result).isEqualTo(new ReturnResult(3, new Summary(6, 0, 0)));
        for (int n = 1; n <= 3; n++) {
            assertThat(data.order(n))
                    .containsEntry("status", 4)
                    .doesNotContainEntry("returned_at", null)
                    .doesNotContainEntry("warehouse_id", null);
            assertThat(data.histories(n))
                    .singleElement()
                    .satisfies(h ->
                            assertThat(h)
                                    .containsEntry("status", 4)
                                    .containsEntry("performed_by", "system")
                                    .containsEntry("fail_reason_code", null));
            assertThat(data.histories(n).getFirst())
                    .containsEntry("performed_at", data.order(n).get("returned_at"))
                    .containsEntry("warehouse_id", data.order(n).get("warehouse_id"));
        }
        assertThat(data.available("K-TTT")).isEqualTo(300);
        assertThat(data.available("K-MD")).isEqualTo(180);
        data.assertCapacityReconciles();
        assertThat(recipients())
                .containsExactly(
                        receiverEmail(1), supplierEmail(1),
                        receiverEmail(2), supplierEmail(2),
                        receiverEmail(3), supplierEmail(3));
        assertThat((String) SMTP.getReceivedMessages()[4].getContent())
                .contains("Mã đơn: " + code(3), "Do đã quá 5 lần");
        assertThat(data.batchLogs())
                .singleElement()
                .satisfies(row ->
                        assertThat(row)
                                .containsEntry("job_name", "RETURN")
                                .containsEntry("trigger_type", "SCHEDULE")
                                .containsEntry("triggered_by", "system")
                                .containsEntry("status", "SUCCESS")
                                .containsEntry("total_count", 3)
                                .containsEntry("success_count", 3)
                                .containsEntry("skipped_count", 0)
                                .containsEntry("error_count", 0)
                                .containsEntry(
                                        "message",
                                        "mail sent=6 skipped=0 failed=0; K-MD:1, K-TTT:2"));
    }

    /** Chỉ đơn trạng thái 3 và thất bại từ 3 lần; đơn đã giao thành công ở lần 4 thì không. */
    @Test
    void b2_02_otherOrdersAreLeftAlone() throws Exception {
        data.newOrderAt("K-MD", 1);
        data.storedOrderAt("K-MD", 2, 0);
        data.storedOrderAt("K-MD", 3, 2);
        data.storedOrderAt("K-MD", 4, 3);
        jdbc.update(
                "UPDATE orders SET status = 2 WHERE order_code = ?", code(4)); // giao được ở lần 4
        jdbc.update("UPDATE warehouse SET available = available + 1 WHERE code = 'K-MD'");

        assertThat(run().returned()).isZero();

        assertThat(data.countByStatus(4)).isZero();
        assertThat(data.available("K-MD")).isEqualTo(180 - 2);
        assertThat(recipients()).isEmpty();
        assertThat(data.batchLogs().getFirst())
                .containsEntry("status", "SUCCESS")
                .containsEntry("total_count", 0)
                .containsEntry("message", null);
    }

    @Test
    void b2_03_takesHundredEarliestDeliveredAndLeavesTheRestForNextRun() throws Exception {
        for (int n = 105; n >= 1; n--) {
            data.storedOrderAt(n % 2 == 0 ? "K-TTT" : "K-SS", n, 3);
        }

        assertThat(run().returned()).isEqualTo(100);
        assertThat(
                        jdbc.queryForList(
                                "SELECT order_code FROM orders WHERE status = 3 ORDER BY 1",
                                String.class))
                .containsExactly(code(101), code(102), code(103), code(104), code(105));

        assertThat(run().returned()).isEqualTo(5);
        assertThat(recipients()).hasSize(210).doesNotHaveDuplicates();
        data.assertCapacityReconciles();
    }

    /** E-05: số chỗ đang bị lệch sẵn thì vẫn hoàn được, chỉ không cộng quá sức chứa. */
    @Test
    void b2_04_releaseIsCappedAtCapacity() {
        for (int n = 1; n <= 33; n++) {
            data.storedOrderAt("K-SD", n, 3);
        }
        int capacity =
                jdbc.queryForObject(
                        "SELECT capacity FROM warehouse WHERE code = 'K-SD'", Integer.class);
        jdbc.update("UPDATE warehouse SET available = capacity - 10 WHERE code = 'K-SD'");

        assertThat(run().returned()).isEqualTo(33);

        assertThat(data.available("K-SD")).isEqualTo(capacity);
    }

    /** B2-05, E-04: không lấy được khóa kho → cả lượt rollback, không mail nào được gửi. */
    @Test
    void b2_05_warehouseLockTimeoutRollsBackWholeRunAndSendsNoMail() throws Exception {
        data.storedOrderAt("K-MD", 1, 3);
        data.storedOrderAt("K-SS", 2, 3);
        try (HeldLock held = HeldLock.warehouse(jdbc, "K-SS")) {
            assertThatThrownBy(this::run).rootCause().hasMessageContaining("lock timeout");
        }

        assertThat(data.countByStatus(3)).isEqualTo(2);
        assertThat(data.histories(1)).isEmpty();
        data.assertCapacityReconciles();
        assertThat(recipients()).isEmpty();
        assertThat(data.batchLogs())
                .singleElement()
                .satisfies(row ->
                        assertThat(row)
                                .containsEntry("status", "FAILED")
                                .hasEntrySatisfying(
                                        "message",
                                        m -> assertThat((String) m).contains("lock timeout")));

        assertThat(run().mail().sent()).isEqualTo(4); // lượt sau xử lý lại đủ
    }

    @Test
    void missingEmailIsCountedAsSkipped() throws Exception {
        data.storedOrderAt("K-MD", 1, 3);
        jdbc.update("UPDATE orders SET receiver_email = NULL");

        assertThat(run().mail()).isEqualTo(new Summary(1, 1, 0));

        assertThat(recipients()).containsExactly(supplierEmail(1));
        assertThat(data.batchLogs().getFirst())
                .containsEntry("success_count", 1)
                .containsEntry("skipped_count", 1);
    }

    /** Q-08: SMTP sập thì đơn vẫn là Hoàn hàng, lượt vẫn SUCCESS và mail không tự gửi lại. */
    @Test
    void smtpDownStillReturnsOrders() throws Exception {
        for (int n = 1; n <= 20; n++) {
            data.storedOrderAt("K-MD", n, 3);
        }
        SMTP.stop();
        OffsetDateTime start = OffsetDateTime.now();

        assertThat(run()).isEqualTo(new ReturnResult(20, new Summary(0, 0, 40)));

        assertThat(Duration.between(start, OffsetDateTime.now())).isLessThan(Duration.ofSeconds(5));
        assertThat(data.countByStatus(4)).isEqualTo(20);
        data.assertCapacityReconciles();
        assertThat(data.batchLogs().getFirst())
                .containsEntry("status", "SUCCESS")
                .containsEntry("success_count", 20)
                .containsEntry("error_count", 40);

        SMTP.start();
        assertThat(run().returned()).isZero();
        assertThat(recipients()).isEmpty();
    }

    /** Giao thất bại sau lúc bắt đầu lượt thì để lượt sau: ngày hoàn không sớm hơn ngày giao. */
    @Test
    void orderDeliveredAfterRunStartIsLeftForNextRun() {
        data.storedOrderAt("K-MD", 1, 3);
        jdbc.update("UPDATE orders SET delivered_at = now() + interval '5 minutes'");

        assertThat(run().returned()).isZero();
    }

    /** Q-RT-1 chạy mỗi giờ trên bảng lớn dần nên phải đi qua index riêng, không quét cả bảng. */
    @Test
    void overdueQueryUsesPartialIndex() {
        List<String> plan = new ArrayList<>();
        jdbc.execute((java.sql.Connection c) -> {
            c.setAutoCommit(false);
            try (var st = c.createStatement()) {
                st.execute("SET LOCAL enable_seqscan = off");
                var rs =
                        st.executeQuery(
                                """
                                EXPLAIN SELECT o.id
                                  FROM orders o JOIN warehouse w ON w.id = o.warehouse_id
                                 WHERE o.status = 3 AND o.fail_count >= 3
                                   AND o.delivered_at <= now()
                                 ORDER BY o.delivered_at, o.id LIMIT 100
                                   FOR UPDATE OF o SKIP LOCKED
                                """);
                while (rs.next()) {
                    plan.add(rs.getString(1));
                }
            } finally {
                c.rollback();
                c.setAutoCommit(true);
            }
            return null;
        });

        assertThat(plan).anyMatch(line -> line.contains("ix_orders_batch_return"));
    }

    private ReturnResult run() {
        return service.run(TriggerType.SCHEDULE, "system").orElseThrow();
    }

    /** Người nhận theo đúng thứ tự SMTP nhận được. */
    private static List<String> recipients() throws MessagingException {
        List<String> result = new ArrayList<>();
        for (MimeMessage m : SMTP.getReceivedMessages()) {
            result.add(m.getRecipients(RecipientType.TO)[0].toString());
        }
        return result;
    }
}
