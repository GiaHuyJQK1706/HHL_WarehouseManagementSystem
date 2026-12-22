package com.hhl.wms.service;

import com.hhl.wms.common.BusinessException;
import com.hhl.wms.common.ErrorCode;
import com.hhl.wms.common.OrderCodeGenerator;
import com.hhl.wms.common.OrderHistoryWriter;
import com.hhl.wms.common.validation.OrderFieldError;
import com.hhl.wms.common.validation.OrderInputValidator;
import com.hhl.wms.dto.order.ImportResult;
import com.hhl.wms.file.ImportWorkbook;
import com.hhl.wms.file.ImportWorkbook.ImportRow;
import com.hhl.wms.file.InvalidImportFileException;
import com.hhl.wms.repository.OrderCommandRepository;
import com.hhl.wms.repository.OrderCommandRepository.NewOrder;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * F-04 import đơn từ Excel (thiết kế 2.7.4), nguyên tắc all-or-nothing (AD-06, NFR-02): kiểm tra
 * hết mọi dòng trước; chỉ khi tất cả hợp lệ mới mở transaction để lưu.
 */
@Service
public class ImportService {

    public static final int MAX_ROWS = 1_000;

    private static final Logger log = LoggerFactory.getLogger(ImportService.class);
    private static final DateTimeFormatter FILE_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final OrderCodeGenerator codeGenerator;
    private final OrderCommandRepository orderCommand;
    private final OrderHistoryWriter historyWriter;
    private final TransactionTemplate tx;
    private final Clock clock;

    public ImportService(
            OrderCodeGenerator codeGenerator,
            OrderCommandRepository orderCommand,
            OrderHistoryWriter historyWriter,
            TransactionTemplate tx,
            Clock clock) {
        this.codeGenerator = codeGenerator;
        this.orderCommand = orderCommand;
        this.historyWriter = historyWriter;
        this.tx = tx;
        this.clock = clock;
    }

    /**
     * Đọc, kiểm tra và lưu file import.
     *
     * @throws BusinessException 400 SYSS-0012 (sai mẫu, không có dòng dữ liệu) hoặc SYSS-0010 (quá
     *     1.000 dòng, quá 99.999 đơn/ngày)
     */
    public ImportOutcome importOrders(InputStream file, String username) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        try (ImportWorkbook workbook = ImportWorkbook.open(file)) {
            List<ImportRow> rows = workbook.readRows();
            if (rows.isEmpty()) {
                throw invalidFile();
            }
            if (rows.size() > MAX_ROWS) {
                throw BusinessException.limitExceeded(MAX_ROWS + " dòng");
            }

            Map<Integer, List<OrderFieldError>> errors = validate(rows);
            if (!errors.isEmpty()) {
                String name = "INB_ImportError_" + now.format(FILE_DATE) + ".xlsx";
                return new ImportOutcome.Rejected(
                        name, workbook.writeErrors(errors), rows.size(), errors.size());
            }
            return new ImportOutcome.Saved(save(rows, username, now));
        } catch (InvalidImportFileException ex) {
            log.info("Import file rejected: {}", ex.getMessage(), ex.getCause());
            throw invalidFile();
        } catch (IOException ex) {
            throw new UncheckedIOException("Cannot write the import error file", ex);
        }
    }

    /** Lỗi theo chỉ số dòng, chỉ gồm dòng có lỗi. Kiểm hết file, không dừng ở lỗi đầu. */
    private static Map<Integer, List<OrderFieldError>> validate(List<ImportRow> rows) {
        Map<Integer, List<OrderFieldError>> errors = new HashMap<>();
        for (ImportRow row : rows) {
            List<OrderFieldError> rowErrors =
                    OrderInputValidator.validate(row.supplier(), row.receiver());
            if (!rowErrors.isEmpty()) {
                errors.put(row.index(), rowErrors);
            }
        }
        return errors;
    }

    /**
     * Lưu N đơn trong 1 transaction; lỗi bất kỳ thì rollback cả đơn, lịch sử và số thứ tự đã cấp.
     *
     * <p>Dùng {@link TransactionTemplate} thay cho {@code @Transactional}: gọi method cùng class
     * không đi qua proxy của Spring nên annotation sẽ không có tác dụng.
     */
    private ImportResult save(List<ImportRow> rows, String username, OffsetDateTime now) {
        return tx.execute(status -> {
            List<String> codes = codeGenerator.next(now.toLocalDate(), rows.size());
            List<NewOrder> orders = new ArrayList<>(rows.size());
            for (int i = 0; i < rows.size(); i++) {
                ImportRow row = rows.get(i);
                orders.add(
                        new NewOrder(
                                codes.get(i),
                                row.supplier().normalized(),
                                row.receiver().normalized()));
            }
            orderCommand.insertAll(orders, now, username);
            historyWriter.writeCreated(codes);
            return new ImportResult(rows.size(), orders.size(), codes.getFirst(), codes.getLast());
        });
    }

    private static BusinessException invalidFile() {
        return new BusinessException(ErrorCode.SYSS_0012, HttpStatus.BAD_REQUEST);
    }
}
