package com.hhl.wms.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hhl.wms.TestcontainersConfiguration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sinh mã trên PostgreSQL thật: đồng thời không trùng (CC-02, CC-07), rollback không nhảy số, chặn
 * 99.999 đơn/ngày. Dùng ngày năm 2099 để không đụng dữ liệu của test khác.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class OrderCodeGeneratorIT {

    private static final LocalDate DAY = LocalDate.of(2099, 1, 15);

    @Autowired OrderCodeGenerator generator;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate jdbc;

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM order_sequence WHERE seq_date >= DATE '2099-01-01'");
    }

    @Test
    void concurrentRequestsGetUniqueContiguousCodes() throws Exception {
        int threads = 16;
        int callsPerThread = 20;
        int blockSize = 5; // luồng chẵn mô phỏng import (cấp 5 số/lần), luồng lẻ tạo đơn lẻ
        Collection<String> codes = new ConcurrentLinkedQueue<>();
        CountDownLatch start = new CountDownLatch(1);

        List<Callable<Void>> tasks = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            int n = t % 2 == 0 ? blockSize : 1;
            tasks.add(() -> {
                start.await(); // mọi luồng cùng xuất phát để tối đa tranh chấp
                for (int i = 0; i < callsPerThread; i++) {
                    codes.addAll(tx.execute(s -> generator.next(DAY, n)));
                }
                return null;
            });
        }
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<Void>> futures = tasks.stream().map(pool::submit).toList();
            start.countDown();
            for (Future<Void> f : futures) {
                f.get();
            }
        }

        int expected = (threads / 2) * callsPerThread * (blockSize + 1);
        List<String> all =
                IntStream.rangeClosed(1, expected)
                        .mapToObj(i -> OrderCodeGenerator.format(DAY, i))
                        .toList();
        assertThat(codes).hasSize(expected).doesNotHaveDuplicates();
        assertThat(codes).containsExactlyInAnyOrderElementsOf(all);
    }

    @Test
    void rolledBackNumberIsReused() {
        String first = tx.execute(s -> generator.next(DAY));
        tx.executeWithoutResult(s -> {
            assertThat(generator.next(DAY)).isEqualTo("DH-990115-00002");
            s.setRollbackOnly();
        });
        String afterRollback = tx.execute(s -> generator.next(DAY));

        assertThat(first).isEqualTo("DH-990115-00001");
        assertThat(afterRollback).isEqualTo("DH-990115-00002");
    }

    @Test
    void sequenceResetsEachDay() {
        tx.execute(s -> generator.next(DAY, 3));

        String nextDay = tx.execute(s -> generator.next(DAY.plusDays(1)));

        assertThat(nextDay).isEqualTo("DH-990116-00001");
    }

    @Test
    void exceedingDailyLimitIsRejectedAndKeepsCounter() {
        jdbc.update("INSERT INTO order_sequence (seq_date, last_value) VALUES (?, ?)", DAY, 99_998);

        String last = tx.execute(s -> generator.next(DAY));

        assertThat(last).isEqualTo("DH-990115-99999");
        assertThatThrownBy(() -> tx.execute(s -> generator.next(DAY)))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.SYSS_0010));
        assertThat(
                        jdbc.queryForObject(
                                "SELECT last_value FROM order_sequence WHERE seq_date = ?",
                                Integer.class,
                                DAY))
                .isEqualTo(99_999);
    }

    @Test
    void refusesToRunOutsideTransaction() {
        assertThatThrownBy(() -> generator.next(DAY))
                .isInstanceOf(IllegalTransactionStateException.class);
    }
}
