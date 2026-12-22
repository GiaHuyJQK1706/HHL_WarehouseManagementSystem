package com.hhl.wms.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.hhl.wms.common.BusinessException;
import com.hhl.wms.common.OrderCodeGenerator;
import com.hhl.wms.common.OrderHistoryWriter;
import com.hhl.wms.config.ClockConfig;
import com.hhl.wms.file.ImportFiles;
import com.hhl.wms.repository.OrderCommandRepository;
import java.io.ByteArrayInputStream;
import java.time.Clock;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Các nhánh F-04 không được chạm DB: file sai mẫu, quá số dòng, có dòng lỗi. */
class ImportServiceTest {

    private final OrderCodeGenerator codes = mock(OrderCodeGenerator.class);
    private final OrderCommandRepository orders = mock(OrderCommandRepository.class);
    private final OrderHistoryWriter history = mock(OrderHistoryWriter.class);
    private final PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);

    /** 17:30 UTC 30/11 = 00:30 ngày 01/12 giờ VN: tên file lỗi phải theo ngày VN. */
    private final Clock clock =
            Clock.fixed(Instant.parse("2026-11-30T17:30:00Z"), ClockConfig.ZONE);

    private final ImportService service =
            new ImportService(codes, orders, history, new TransactionTemplate(txManager), clock);

    @Test
    void invalidRowsReturnErrorFileWithoutOpeningTransaction() {
        ImportOutcome outcome = run(ImportFiles.sample("INB_ImportData_sample_error.xlsx"));

        assertThat(outcome)
                .isInstanceOfSatisfying(
                        ImportOutcome.Rejected.class,
                        r -> {
                            assertThat(r.fileName()).isEqualTo("INB_ImportError_20261201.xlsx");
                            assertThat(r.totalRows()).isEqualTo(3);
                            assertThat(r.errorRows()).isEqualTo(2);
                            assertThat(r.file()).isNotEmpty();
                        });
        verifyNoInteractions(txManager, codes, orders, history);
    }

    @Test
    void templateWithoutDataIsSyss0012() {
        assertRejected(ImportFiles.template(), "SYSS-0012", "File không đúng định dạng/mẫu");
    }

    @Test
    void unreadableFileIsSyss0012() {
        assertRejected(new byte[] {1, 2, 3}, "SYSS-0012", "File không đúng định dạng/mẫu");
    }

    @Test
    void moreThan1000RowsIsSyss0010() {
        assertRejected(
                ImportFiles.valid(1_001), "SYSS-0010", "Giá trị vượt quá quy định 1000 dòng");
    }

    private ImportOutcome run(byte[] file) {
        return service.importOrders(new ByteArrayInputStream(file), "user01");
    }

    private void assertRejected(byte[] file, String code, String message) {
        assertThatThrownBy(() -> run(file))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        ex -> {
                            assertThat(ex.getErrorCode().code()).isEqualTo(code);
                            assertThat(ex.getStatus().value()).isEqualTo(400);
                            assertThat(ex.getMessage()).isEqualTo(message);
                        });
        verifyNoInteractions(txManager, codes, orders, history);
    }
}
