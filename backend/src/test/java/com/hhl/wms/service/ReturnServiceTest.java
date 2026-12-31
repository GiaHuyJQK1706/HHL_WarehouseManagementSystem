package com.hhl.wms.service;

import static com.hhl.wms.service.mail.ReturnedOrders.order;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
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
import com.hhl.wms.config.ReturnProperties;
import com.hhl.wms.repository.ReturnRepository;
import com.hhl.wms.service.ReturnService.ReturnResult;
import com.hhl.wms.service.mail.ReturnMailSender;
import com.hhl.wms.service.mail.ReturnMailSender.Summary;
import com.hhl.wms.service.mail.ReturnedOrder;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

/**
 * F-09: thứ tự các bước và ranh giới giữa T1 với phần gửi mail. Phần khóa lượt và ghi FAILED dùng
 * chung đã kiểm ở {@code DispatchServiceTest}; SQL và mail thật kiểm ở {@code ReturnIT}.
 */
class ReturnServiceTest {

    private static final long LOG_ID = 318;
    private static final String KEY = "WMS_RETURN";

    private final ReturnRepository repo = mock(ReturnRepository.class);
    private final WarehouseCapacityService capacity = mock(WarehouseCapacityService.class);
    private final OrderHistoryWriter history = mock(OrderHistoryWriter.class);
    private final BatchLockService lock = mock(BatchLockService.class);
    private final BatchLogService batchLog = mock(BatchLogService.class);
    private final PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
    private final ReturnMailSender mailSender = mock(ReturnMailSender.class);
    private final Clock clock =
            Clock.fixed(Instant.parse("2026-11-30T09:00:00Z"), ClockConfig.ZONE);
    private final OffsetDateTime runAt = OffsetDateTime.now(clock);

    private final ReturnService service =
            new ReturnService(
                    repo,
                    capacity,
                    history,
                    new BatchRunner(lock, batchLog, txManager),
                    mailSender,
                    new ReturnProperties(
                            100, 3, KEY, Duration.ofSeconds(5), Duration.ofSeconds(60)),
                    clock);

    /** 3 đơn: 2 đơn ở kho id 7 (lấy trước), 1 đơn ở kho id 3. */
    private final List<ReturnedOrder> orders =
            List.of(
                    order(1, 3, 7, "K-A", "r1", "s1"),
                    order(2, 4, 3, "K-B", null, "s2"),
                    order(3, 3, 7, "K-A", "r3", "s3"));

    @BeforeEach
    void threeOverdueOrders() {
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(lock.tryLock(KEY)).thenReturn(true);
        when(batchLog.start(any(), any(), any(), any())).thenReturn(LOG_ID);
        when(repo.lockOverdueOrders(3, runAt, 100)).thenReturn(orders);
        when(mailSender.sendAll(orders)).thenReturn(new Summary(4, 1, 1));
    }

    @Test
    void returnsOrdersThenReleasesWarehousesInIdOrderThenCommitsThenSendsMail() {
        ReturnResult result = run();

        assertThat(result).isEqualTo(new ReturnResult(3, new Summary(4, 1, 1)));
        InOrder order = inOrder(lock, batchLog, repo, history, capacity, txManager, mailSender);
        order.verify(lock).limitWaits(Duration.ofSeconds(5), Duration.ofSeconds(60));
        order.verify(lock).tryLock(KEY);
        order.verify(batchLog)
                .start(BatchJob.RETURN, TriggerType.SCHEDULE, HistoryEntry.SYSTEM, runAt);
        order.verify(repo).lockOverdueOrders(3, runAt, 100);
        order.verify(repo).markReturned(orders, runAt);
        order.verify(history)
                .writeAll(
                        List.of(
                                HistoryEntry.returned(1, 7, HistoryEntry.SYSTEM, runAt),
                                HistoryEntry.returned(2, 3, HistoryEntry.SYSTEM, runAt),
                                HistoryEntry.returned(3, 7, HistoryEntry.SYSTEM, runAt)));
        order.verify(capacity).release(3, 1, runAt);
        order.verify(capacity).release(7, 2, runAt);
        order.verify(txManager).commit(any());
        order.verify(mailSender).sendAll(orders);
        // total/success đếm đơn, skipped/error đếm mail (thiết kế 2.9.3 bước 9).
        order.verify(batchLog)
                .succeed(
                        LOG_ID,
                        runAt,
                        new Counts(3, 3, 1, 1),
                        "mail sent=4 skipped=1 failed=1; K-A:2, K-B:1");
    }

    @Test
    void noOverdueOrdersIsSuccessWithZeroCounts() {
        when(repo.lockOverdueOrders(3, runAt, 100)).thenReturn(List.of());
        when(mailSender.sendAll(List.of())).thenReturn(new Summary(0, 0, 0));

        assertThat(run().returned()).isZero();
        verifyNoInteractions(capacity, history);
        verify(batchLog).succeed(LOG_ID, runAt, new Counts(0, 0, 0, 0), null);
    }

    /** B2-05: T1 lỗi thì rollback và không mail nào được gửi. */
    @Test
    void errorInTransactionRollsBackAndSendsNoMail() {
        IllegalStateException boom = new IllegalStateException("no such warehouse");
        doThrow(boom).when(capacity).release(anyLong(), anyInt(), any());

        assertThatThrownBy(this::run).isSameAs(boom);

        verify(txManager).rollback(any());
        verify(batchLog).fail(eq(LOG_ID), contains("no such warehouse"));
        verifyNoInteractions(mailSender);
    }

    /** Commit lỗi (mất kết nối DB) thì đơn chưa chắc đã đổi trạng thái: cũng không gửi mail. */
    @Test
    void failedCommitSendsNoMail() {
        doThrow(new IllegalStateException("commit failed")).when(txManager).commit(any());

        assertThatThrownBy(this::run).hasMessage("commit failed");

        verifyNoInteractions(mailSender);
    }

    @Test
    void skippedRunSendsNoMail() {
        when(lock.tryLock(KEY)).thenReturn(false);

        assertThat(service.run(TriggerType.SCHEDULE, HistoryEntry.SYSTEM)).isEmpty();

        verifyNoInteractions(repo, mailSender);
    }

    private ReturnResult run() {
        return service.run(TriggerType.SCHEDULE, HistoryEntry.SYSTEM).orElseThrow();
    }
}
