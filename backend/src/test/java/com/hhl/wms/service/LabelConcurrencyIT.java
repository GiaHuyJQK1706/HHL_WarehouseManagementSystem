package com.hhl.wms.service;

import static com.hhl.wms.service.OrderTestData.code;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hhl.wms.TestcontainersConfiguration;
import com.hhl.wms.common.BusinessException;
import com.hhl.wms.common.ErrorCode;
import com.hhl.wms.dto.order.DeliveryRequest;
import com.hhl.wms.file.LabelFiles;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** Xuất nhãn chạy cùng lúc với xác nhận giao và với các lần xuất khác. */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Timeout(60) // phải chờ khóa thì test đỏ, không treo CI
class LabelConcurrencyIT {

    @Autowired LabelService service;
    @Autowired DeliveryService delivery;
    @Autowired JdbcTemplate jdbc;

    private final ExecutorService pool = Executors.newFixedThreadPool(6);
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

    /**
     * Người khác đang xác nhận giao (giữ khóa đơn, chưa commit): xuất nhãn không phải chờ và in
     * theo trạng thái đã commit gần nhất.
     */
    @Test
    void doesNotWaitForAnOrderBeingDelivered() throws Exception {
        data.storedOrderAt("K-MD", 1, 0);
        try (HeldLock lock =
                HeldLock.acquire(
                        jdbc, "SELECT 1 FROM orders WHERE order_code = ? FOR UPDATE", code(1))) {
            assertThat(service.export(List.of(code(1))).content()).isNotEmpty();
        }
    }

    /** Đơn được giao xong sau khi người dùng đã chọn: lần xuất bị từ chối, không in nhãn cũ. */
    @Test
    void orderDeliveredAfterSelectionIsRejected() {
        data.storedOrderAt("K-MD", 1, 0);
        data.storedOrderAt("K-MD", 2, 0);
        delivery.confirm(code(2), new DeliveryRequest(DeliveryRequest.SUCCESS, null), "user02");

        assertThatThrownBy(() -> service.export(List.of(code(1), code(2))))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.SYSS_0014));
    }

    /** 6 người xuất cùng lúc các đơn khác nhau: file của ai chỉ có đơn và mã vạch của người đó. */
    @Test
    void simultaneousExportsDoNotMix() throws Exception {
        for (int n = 1; n <= 30; n++) {
            data.storedOrderAt("K-MD", n, n % 2);
        }
        CyclicBarrier start = new CyclicBarrier(6);
        List<Future<byte[]>> files = new ArrayList<>();
        for (int user = 0; user < 6; user++) {
            List<String> codes = codesOf(user);
            files.add(
                    pool.submit(() -> {
                        start.await();
                        return service.export(codes).content();
                    }));
        }
        for (int user = 0; user < 6; user++) {
            try (XSSFWorkbook wb = LabelFiles.open(files.get(user).get())) {
                assertThat(LabelFiles.sheetNames(wb)).isEqualTo(codesOf(user));
                for (String code : codesOf(user)) {
                    XSSFSheet sheet = wb.getSheet(code);
                    assertThat(LabelFiles.text(sheet, "A2")).isEqualTo("Mã đơn: " + code);
                    assertThat(LabelFiles.scanCode128(sheet)).isEqualTo(code);
                    assertThat(LabelFiles.scanQr(sheet)).endsWith("/orders/" + code);
                }
            }
        }
    }

    /** 5 đơn của người thứ {@code user}, không trùng với người khác. */
    private static List<String> codesOf(int user) {
        return IntStream.rangeClosed(user * 5 + 1, user * 5 + 5)
                .mapToObj(OrderTestData::code)
                .toList();
    }
}
