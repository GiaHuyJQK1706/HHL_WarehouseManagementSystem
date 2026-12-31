package com.hhl.wms.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.hhl.wms.batch.BatchJob;
import com.hhl.wms.batch.BatchLockService;
import com.hhl.wms.batch.BatchLogService;
import com.hhl.wms.batch.BatchLogService.Counts;
import com.hhl.wms.batch.BatchRunner;
import com.hhl.wms.batch.TriggerType;
import com.hhl.wms.common.HistoryEntry;
import com.hhl.wms.common.OrderHistoryWriter;
import com.hhl.wms.config.ClockConfig;
import com.hhl.wms.config.DispatchProperties;
import com.hhl.wms.dto.dispatch.DispatchResult;
import com.hhl.wms.repository.DispatchRepository;
import com.hhl.wms.service.dispatch.WarehouseSelector.Order;
import com.hhl.wms.service.dispatch.WarehouseSelector.Warehouse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

/**
 * F-05: thứ tự các bước, ranh giới transaction và cách ghi batch_log khi có lỗi. Khóa và SQL thật
 * kiểm ở {@code DispatchIT}, {@code DispatchConcurrencyIT}.
 */
class DispatchServiceTest {

    private static final long LOG_ID = 152;
    private static final String KEY = "WMS_DISPATCH";

    private final DispatchRepository repo = mock(DispatchRepository.class);
    private final WarehouseCapacityService capacity = mock(WarehouseCapacityService.class);
    private final OrderHistoryWriter history = mock(OrderHistoryWriter.class);
    private final BatchLockService lock = mock(BatchLockService.class);
    private final BatchLogService batchLog = mock(BatchLogService.class);
    private final PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
    private final Clock clock =
            Clock.fixed(Instant.parse("2026-11-30T09:50:00Z"), ClockConfig.ZONE);
    private final OffsetDateTime runAt = OffsetDateTime.now(clock);

    private final DispatchService service =
            new DispatchService(
                    repo,
                    capacity,
                    history,
                    new BatchRunner(lock, batchLog, txManager),
                    new DispatchProperties(100, KEY, Duration.ofSeconds(5), Duration.ofSeconds(60)),
                    clock);

    /** 3 đơn: 2 đơn cạnh kho id 7, 1 đơn cạnh kho id 3; kho 7 chỉ còn 1 chỗ, kho 3 còn 1 chỗ. */
    @BeforeEach
    void twoSlotsForThreeOrders() {
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(lock.tryLock(KEY)).thenReturn(true);
        when(batchLog.start(any(), any(), any(), any())).thenReturn(LOG_ID);
        when(repo.lockNewOrders(runAt, 100))
                .thenReturn(
                        List.of(
                                new Order(1, "DH-1", 21.00, 105.8),
                                new Order(2, "DH-2", 21.30, 105.8),
                                new Order(3, "DH-3", 21.00, 105.8)));
        when(repo.findWarehouses())
                .thenReturn(
                        List.of(
                                new Warehouse(7, "K-A", 21.00, 105.8, 1),
                                new Warehouse(3, "K-B", 21.30, 105.8, 1)));
    }

    @Test
    void assignsOrdersThenReservesWarehousesInIdOrderThenCommitsThenLogsSuccess() {
        DispatchResult result = service.run(TriggerType.MANUAL, "user01").orElseThrow();

        assertThat(result).isEqualTo(new DispatchResult(LOG_ID, 3, 2, 1, runAt, runAt));
        InOrder order = inOrder(lock, batchLog, repo, history, capacity, txManager);
        order.verify(lock).limitWaits(Duration.ofSeconds(5), Duration.ofSeconds(60));
        order.verify(lock).tryLock(KEY);
        order.verify(batchLog).start(BatchJob.DISPATCH, TriggerType.MANUAL, "user01", runAt);
        order.verify(repo).lockNewOrders(runAt, 100);
        order.verify(repo).markStored(any(), eq(runAt));
        order.verify(history)
                .writeAll(
                        List.of(
                                HistoryEntry.stored(1, 7, "user01", runAt),
                                HistoryEntry.stored(2, 3, "user01", runAt)));
        order.verify(capacity).reserve(3, 1, runAt);
        order.verify(capacity).reserve(7, 1, runAt);
        order.verify(txManager).commit(any());
        order.verify(batchLog).succeed(LOG_ID, runAt, new Counts(3, 2, 1, 0), "K-A:1, K-B:1");
    }

    @Test
    void lockedByAnotherRunRollsBackFirstThenLogsSkipped() {
        when(lock.tryLock(KEY)).thenReturn(false);

        assertThat(service.run(TriggerType.SCHEDULE, HistoryEntry.SYSTEM)).isEmpty();

        InOrder order = inOrder(txManager, batchLog);
        // commit() với cờ rollback-only: transaction manager thật sẽ rollback.
        order.verify(txManager).commit(argThat(TransactionStatus::isRollbackOnly));
        order.verify(batchLog)
                .skipped(BatchJob.DISPATCH, TriggerType.SCHEDULE, HistoryEntry.SYSTEM, runAt);
        verify(batchLog, never()).start(any(), any(), any(), any());
        verifyNoInteractions(repo, history, capacity);
    }

    /** E-02: không có đơn mới thì không đọc kho, vẫn là 1 lượt SUCCESS. */
    @Test
    void noNewOrdersIsSuccessWithZeroCounts() {
        when(repo.lockNewOrders(runAt, 100)).thenReturn(List.of());

        DispatchResult result = service.run(TriggerType.MANUAL, "user01").orElseThrow();

        assertThat(result.totalCount()).isZero();
        verify(repo, never()).findWarehouses();
        verify(batchLog).succeed(LOG_ID, runAt, new Counts(0, 0, 0, 0), null);
    }

    /** E-05: lỗi giữa lượt → rollback trước, ghi FAILED sau, ném lại đúng lỗi gốc. */
    @Test
    void errorRollsBackThenLogsFailedAndRethrows() {
        IllegalStateException boom = new IllegalStateException("no slot");
        doThrow(boom).when(capacity).reserve(anyLong(), anyInt(), any());

        assertThatThrownBy(() -> service.run(TriggerType.MANUAL, "user01")).isSameAs(boom);

        InOrder order = inOrder(txManager, batchLog);
        order.verify(txManager).rollback(any());
        order.verify(batchLog).fail(eq(LOG_ID), contains("no slot"));
        verify(batchLog, never()).succeed(anyLong(), any(), any(), any());
    }

    /** E-06: DB sập nên cũng không ghi được batch_log; lỗi gốc không được bị che mất. */
    @Test
    void failureWhileLoggingFailureKeepsOriginalError() {
        IllegalStateException boom = new IllegalStateException("db down");
        when(repo.findWarehouses()).thenThrow(boom);
        RuntimeException logError = new RuntimeException("log failed");
        doThrow(logError).when(batchLog).fail(anyLong(), any());

        assertThatThrownBy(() -> service.run(TriggerType.MANUAL, "user01"))
                .isSameAs(boom)
                .hasSuppressedException(logError);
    }

    /** Đơn đã commit thì người dùng phải nhận kết quả thành công, dù cập nhật batch_log bị lỗi. */
    @Test
    void errorAfterCommitIsNotReportedAsFailedRun() {
        doThrow(new RuntimeException("log failed"))
                .when(batchLog)
                .succeed(anyLong(), any(), any(), any());

        assertThat(service.run(TriggerType.MANUAL, "user01")).isPresent();
        verify(batchLog, never()).fail(anyLong(), any());
    }
}
