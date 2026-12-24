package com.hhl.wms.service;

import static com.hhl.wms.service.DispatchTestData.code;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hhl.wms.TestcontainersConfiguration;
import com.hhl.wms.batch.BatchLockService;
import com.hhl.wms.batch.BatchLogService;
import com.hhl.wms.batch.TriggerType;
import com.hhl.wms.dto.dispatch.DispatchResult;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/** BATCH-01 và API-10 trên PostgreSQL thật (test plan IT-B1; thiết kế 2.8.6 E-01 → E-07). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class DispatchIT {

    @Autowired DispatchService service;
    @Autowired WarehouseCapacityService capacity;
    @Autowired BatchLockService batchLock;
    @Autowired BatchLogService batchLog;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;

    private DispatchTestData data;

    @BeforeEach
    void setUp() {
        data = new DispatchTestData(jdbc);
        data.reset();
    }

    @AfterEach
    void cleanUp() {
        data.reset();
    }

    @Test
    void b1_01_takesHundredOldestOrdersAndLeavesTheRestForNextRun() throws Exception {
        // Chèn từ mới đến cũ để chắc chắn thứ tự lấy theo created_at, không theo id.
        for (int n = 101; n >= 1; n--) {
            data.newOrderAt(n % 2 == 0 ? "K-TTT" : "K-SS", n);
        }

        DispatchResult first = service.run(TriggerType.SCHEDULE, "system").orElseThrow();

        assertThat(first.totalCount()).isEqualTo(100);
        assertThat(first.assignedCount()).isEqualTo(100);
        assertThat(
                        jdbc.queryForList(
                                "SELECT order_code FROM orders WHERE status = 0", String.class))
                .containsExactly(code(101));
        assertThat(data.available("K-TTT")).isEqualTo(300 - 50);
        assertThat(data.available("K-SS")).isEqualTo(380 - 50);
        assertThat(
                        jdbc.queryForList(
                                "SELECT DISTINCT performed_by FROM order_history", String.class))
                .containsExactly("system");
        data.assertOneStoredHistoryPerStoredOrder();
        data.assertCapacityReconciles();
        assertThat(data.batchLogs())
                .singleElement()
                .satisfies(row ->
                        assertThat(row)
                                .containsEntry("job_name", "DISPATCH")
                                .containsEntry("trigger_type", "SCHEDULE")
                                .containsEntry("triggered_by", "system")
                                .containsEntry("status", "SUCCESS")
                                .containsEntry("total_count", 100)
                                .containsEntry("success_count", 100)
                                .containsEntry("skipped_count", 0)
                                .containsEntry("message", "K-SS:50, K-TTT:50"));

        DispatchResult second = service.run(TriggerType.SCHEDULE, "system").orElseThrow();
        assertThat(second.assignedCount()).isEqualTo(1);
        assertThat(data.countByStatus(0)).isZero();
        data.assertCapacityReconciles();
    }

    @Test
    void b1_02_manualRunViaApiRecordsUsername() throws Exception {
        data.newOrderAt("K-MD", 1);

        run(login())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SYSS-0001"))
                .andExpect(jsonPath("$.data.batchLogId").isNumber())
                .andExpect(jsonPath("$.data.totalCount").value(1))
                .andExpect(jsonPath("$.data.assignedCount").value(1))
                .andExpect(jsonPath("$.data.skippedCount").value(0))
                .andExpect(jsonPath("$.data.startedAt").isNotEmpty())
                .andExpect(jsonPath("$.data.finishedAt").isNotEmpty());

        assertThat(jdbc.queryForObject("SELECT performed_by FROM order_history", String.class))
                .isEqualTo("user01");
        assertThat(data.batchLogs().getFirst())
                .containsEntry("trigger_type", "MANUAL")
                .containsEntry("triggered_by", "user01");
    }

    /** CC-01: giữ khóa ở transaction ngoài rồi gọi API trên cùng thread (API mở kết nối khác). */
    @Test
    void b1_03_returns409WhenAnotherRunHoldsTheLock() throws Exception {
        data.newOrderAt("K-MD", 1);
        String token = login();
        try (var held = jdbc.getDataSource().getConnection()) {
            held.setAutoCommit(false);
            held.createStatement()
                    .execute("SELECT pg_advisory_xact_lock(hashtext('WMS_DISPATCH'))");

            run(token)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("SYSS-0002"))
                    .andExpect(
                            jsonPath("$.message")
                                    .value(
                                            "Đang có lượt điều phối khác chạy, vui lòng thử lại"
                                                    + " sau."));
            held.rollback();
        }

        assertThat(data.countByStatus(0)).isEqualTo(1);
        assertThat(data.batchLogs())
                .singleElement()
                .satisfies(row ->
                        assertThat(row)
                                .containsEntry("status", "SKIPPED")
                                .doesNotContainEntry("finished_at", null));
        // Khóa đã nhả thì lượt sau chạy bình thường.
        run(token).andExpect(status().isOk());
    }

    /** E-04: dòng kho bị giữ > 5 giây → cả lượt rollback, kể cả đơn vào kho khác. */
    @Test
    void b1_04_warehouseLockTimeoutRollsBackWholeRun() throws Exception {
        data.newOrderAt("K-MD", 1);
        data.newOrderAt("K-SS", 2);
        try (var held = jdbc.getDataSource().getConnection()) {
            held.setAutoCommit(false);
            held.createStatement()
                    .execute("UPDATE warehouse SET available = available WHERE code = 'K-SS'");

            assertThatThrownBy(() -> service.run(TriggerType.SCHEDULE, "system"))
                    .rootCause()
                    .hasMessageContaining("lock timeout");
            held.rollback();
        }

        assertNothingChanged(2);
        assertThat(data.batchLogs().getFirst())
                .containsEntry("status", "FAILED")
                .hasEntrySatisfying(
                        "message", m -> assertThat((String) m).contains("lock timeout"));
    }

    @Test
    void noNewOrdersIsSuccessWithZeroTotal() throws Exception {
        run(login()).andExpect(status().isOk()).andExpect(jsonPath("$.data.totalCount").value(0));
        assertThat(data.batchLogs().getFirst()).containsEntry("status", "SUCCESS");
    }

    /** E-03, BR-07: mọi kho đầy thì đơn giữ trạng thái 0, có chỗ lại thì lượt sau xếp được. */
    @Test
    void allWarehousesFullKeepsOrdersNew() {
        data.newOrderAt("K-MD", 1);
        data.fillAll();

        DispatchResult full = service.run(TriggerType.SCHEDULE, "system").orElseThrow();

        assertThat(full.assignedCount()).isZero();
        assertThat(full.skippedCount()).isEqualTo(1);
        assertThat(data.countByStatus(0)).isEqualTo(1);
        assertThat(data.batchLogs().getFirst())
                .containsEntry("status", "SUCCESS")
                .containsEntry("skipped_count", 1);

        tx.executeWithoutResult(
                s -> capacity.release(data.warehouseId("K-SS"), 1, OffsetDateTime.now()));
        service.run(TriggerType.SCHEDULE, "system");
        assertThat(
                        jdbc.queryForObject(
                                """
                                SELECT w.code FROM orders o JOIN warehouse w ON w.id = o.warehouse_id
                                """,
                                String.class))
                .isEqualTo("K-SS");
        assertThat(data.available("K-SS")).isZero();
    }

    /** Đơn tạo sau lúc bắt đầu lượt để lượt sau: ngày lưu kho không được sớm hơn ngày tạo. */
    @Test
    void orderCreatedAfterRunStartIsLeftForNextRun() {
        data.newOrderAt("K-MD", 1, OffsetDateTime.now().plusMinutes(5));

        assertThat(service.run(TriggerType.SCHEDULE, "system").orElseThrow().totalCount()).isZero();
    }

    @Test
    void requiresToken() throws Exception {
        mvc.perform(post("/api/dispatch/run")).andExpect(status().isUnauthorized());
        assertThat(data.batchLogs()).isEmpty();
    }

    /** E-07: chỉ đóng dòng RUNNING cũ hơn 30 phút, không đụng lượt có thể đang chạy. */
    @Test
    void startupClosesInterruptedRunsOnly() {
        for (String age : new String[] {"31 minutes", "1 minute"}) {
            jdbc.update(
                    """
                    INSERT INTO batch_log (job_name, trigger_type, triggered_by, status, started_at)
                    VALUES ('DISPATCH', 'SCHEDULE', 'system', 'RUNNING', now() - ?::interval)
                    """,
                    age);
        }

        batchLog.closeInterruptedRuns();

        assertThat(data.batchLogs())
                .extracting(r -> r.get("status"), r -> r.get("message"))
                .containsExactly(tuple("FAILED", "interrupted"), tuple("RUNNING", null));
    }

    /** E-05: trừ quá số chỗ là lỗi logic; cộng thì không vượt sức chứa (BR-06). */
    @Test
    void capacityNeverGoesBelowZeroOrAboveCapacity() {
        long md = data.warehouseId("K-MD");
        OffsetDateTime now = OffsetDateTime.now();

        assertThatThrownBy(() -> tx.executeWithoutResult(s -> capacity.reserve(md, 181, now)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("cannot reserve 181");
        tx.executeWithoutResult(s -> capacity.reserve(md, 180, now));
        assertThat(data.available("K-MD")).isZero();
        tx.executeWithoutResult(s -> capacity.release(md, 500, now));
        assertThat(data.available("K-MD")).isEqualTo(180);
    }

    /** Khóa chỉ có nghĩa trong transaction, gọi ngoài phải báo lỗi thay vì chạy không khóa. */
    @Test
    void locksRefuseToRunOutsideTransaction() {
        assertThatThrownBy(() -> batchLock.tryLock("WMS_DISPATCH"))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> capacity.reserve(1, 1, OffsetDateTime.now()))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    private ResultActions run(String token) throws Exception {
        return mvc.perform(post("/api/dispatch/run").header("Authorization", "Bearer " + token));
    }

    private String login() throws Exception {
        String body =
                mvc.perform(
                                post("/api/auth/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {"username":"user01","password":"User@123","warehouseCode":"K-MD"}
                                                """))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return body.replaceAll(".*\"accessToken\":\"([^\"]+)\".*", "$1");
    }

    private void assertNothingChanged(int newOrders) throws Exception {
        assertThat(data.countByStatus(0)).isEqualTo(newOrders);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM order_history", Integer.class))
                .isZero();
        data.assertCapacityReconciles();
    }
}
