package com.hhl.wms.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hhl.wms.common.ApiResponse.FieldErrorItem;
import com.hhl.wms.common.BusinessException;
import com.hhl.wms.common.ErrorCode;
import com.hhl.wms.config.AppProperties;
import com.hhl.wms.config.ClockConfig;
import com.hhl.wms.dto.label.LabelFile;
import com.hhl.wms.dto.label.LabelOrder;
import com.hhl.wms.dto.label.LabelOrder.Party;
import com.hhl.wms.dto.label.LabelOrder.Warehouse;
import com.hhl.wms.entity.OrderStatus;
import com.hhl.wms.file.LabelFiles;
import com.hhl.wms.repository.LabelRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.HttpStatus;

/** F-07 mức service (test plan LB-06, LB-07). Nội dung file kiểm ở {@code LabelWorkbookTest}. */
class LabelServiceTest {

    private static final String A = "DH-261207-00001";
    private static final String B = "DH-261207-00002";
    private static final String C = "DH-261207-00003";
    private static final String D = "DH-261207-00004";

    /** 17:30 UTC ngày 28 = 00:30 ngày 29 giờ VN. */
    private final Clock clock =
            Clock.fixed(Instant.parse("2026-12-28T17:30:00Z"), ClockConfig.ZONE);

    private final LabelRepository repo = mock(LabelRepository.class);
    private final LabelService service =
            new LabelService(repo, new AppProperties("https://wms.example.com", null), clock);

    /** Tên file theo ngày Việt Nam, kể cả khi ngày UTC còn là hôm trước (AD-09, FL-07). */
    @Test
    void fileNameUsesVietnamDate() {
        givenOrders(order(A, OrderStatus.STORED));
        assertThat(service.export(List.of(A)).fileName()).isEqualTo("Labels_20261229.xlsx");
    }

    /** DB trả theo thứ tự bất kỳ; nhãn vẫn theo thứ tự chọn, mã trùng in 1 lần. */
    @Test
    void keepsRequestedOrderAndDropsDuplicates() throws Exception {
        givenOrders(
                order(A, OrderStatus.STORED),
                order(B, OrderStatus.FAILED),
                order(C, OrderStatus.STORED));

        LabelFile file = service.export(List.of(C, A, C, B, A));

        try (XSSFWorkbook wb = LabelFiles.open(file.content())) {
            assertThat(LabelFiles.sheetNames(wb)).containsExactly(C, A, B);
            assertThat(LabelFiles.scanQr(wb.getSheet(B)))
                    .isEqualTo("https://wms.example.com/orders/" + B);
        }
        verify(repo).findByCodes(List.of(C, A, B));
    }

    /** LB-07. */
    @ParameterizedTest
    @EnumSource(names = {"NEW", "DELIVERED", "RETURNED"})
    void otherStatusesRejectTheWholeExport(OrderStatus status) {
        givenOrders(order(A, OrderStatus.STORED), order(B, status));
        assertRejected(
                List.of(A, B),
                ErrorCode.SYSS_0014,
                HttpStatus.CONFLICT,
                new FieldErrorItem(
                        "orderCodes[1]",
                        "SYSS-0014",
                        "Đơn hàng không ở trạng thái cho phép xuất nhãn: " + B));
    }

    /**
     * LB-06: liệt kê mọi mã sai; vị trí là vị trí trong request, kể cả khi có mã trùng đứng trước.
     */
    @Test
    void listsEveryMissingCodeAtItsRequestPosition() {
        givenOrders(order(A, OrderStatus.STORED));
        assertRejected(
                Arrays.asList(A, A, B, "abc", null),
                ErrorCode.SYSS_1100,
                HttpStatus.NOT_FOUND,
                missing(2, B),
                missing(3, "abc"),
                missing(4, "null"));
        verify(repo).findByCodes(List.of(A, B)); // mã sai định dạng không xuống DB
    }

    /** Có cả hai loại lỗi thì báo "không tồn tại" trước (2.7.7 bước 2 rồi bước 3). */
    @Test
    void missingIsReportedBeforeWrongStatus() {
        givenOrders(order(A, OrderStatus.DELIVERED), order(C, OrderStatus.NEW));
        assertRejected(List.of(A, D, C), ErrorCode.SYSS_1100, HttpStatus.NOT_FOUND, missing(1, D));
    }

    private static FieldErrorItem missing(int position, String code) {
        return new FieldErrorItem(
                "orderCodes[" + position + "]",
                "SYSS-1100",
                "Đơn hàng không tồn tại trong hệ thống: " + code);
    }

    private void givenOrders(LabelOrder... orders) {
        when(repo.findByCodes(any())).thenReturn(List.of(orders));
    }

    private void assertRejected(
            List<String> codes, ErrorCode error, HttpStatus status, FieldErrorItem... details) {
        assertThatThrownBy(() -> service.export(codes))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        e -> {
                            assertThat(e.getErrorCode()).isEqualTo(error);
                            assertThat(e.getStatus()).isEqualTo(status);
                            assertThat(e.getErrors()).containsExactly(details);
                        });
    }

    private static LabelOrder order(String code, OrderStatus status) {
        Party party = new Party("BNH Ví Dụ C", "Số 6 đường Ví Dụ", "0000000103");
        return new LabelOrder(
                code,
                status,
                OffsetDateTime.parse("2026-12-07T09:40:00+07:00"),
                party,
                party,
                status == OrderStatus.NEW ? null : new Warehouse("K-MD", "Kho Miếu Đầm", "Hà Nội"));
    }
}
