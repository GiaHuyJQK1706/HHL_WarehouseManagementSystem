package com.hhl.wms.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInRelativeOrder;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hhl.wms.TestcontainersConfiguration;
import com.hhl.wms.config.ClockConfig;
import com.hhl.wms.file.LabelFiles;
import com.hhl.wms.security.CurrentUser;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

/**
 * API-11 trên PostgreSQL thật: từ request đến file tải về, HTTP status và mã lỗi (test plan LB-01,
 * LB-03 → LB-07).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class LabelExportIT {

    private static final String XLSX =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    /** Đơn 1–12: số lẻ Lưu kho, số chẵn Giao thất bại, đều ở K-ND. */
    @BeforeEach
    void orders() {
        jdbc.update(
                """
                INSERT INTO orders (order_code, status, warehouse_id, stored_at, fail_count,
                       supplier_name, supplier_address, supplier_phone, supplier_lat, supplier_lon,
                       receiver_name, receiver_address, receiver_phone, receiver_lat, receiver_lon,
                       created_at, created_by)
                SELECT 'DH-991231-' || lpad(n::text, 5, '0'), CASE n % 2 WHEN 1 THEN 1 ELSE 3 END,
                       w.id, now(), 1 - n % 2,
                       'NCC ' || n, 'Số 1 đường Ví Dụ', '0000000101', 21, 105.7,
                       'BNH ' || n, 'Số 2 đường Ví Dụ', '0000000201', 21, 105.7,
                       '2026-11-30T17:05:00Z', 'user01'
                  FROM generate_series(1, 12) n, warehouse w
                 WHERE w.code = 'K-ND'
                """);
    }

    /** LB-01: 10 đơn (biên trên), trạng thái 1 và 3 lẫn nhau, thứ tự chọn ngược thứ tự mã. */
    @Test
    void exportsTenOrdersInSelectedOrder() throws Exception {
        String[] codes =
                IntStream.iterate(10, n -> n - 1)
                        .limit(10)
                        .mapToObj(LabelExportIT::code)
                        .toArray(String[]::new);
        String today =
                LocalDate.now(ClockConfig.ZONE).format(DateTimeFormatter.ofPattern("yyyyMMdd"));

        byte[] file =
                export(codes)
                        .andExpect(status().isOk())
                        .andExpect(content().contentType(XLSX))
                        .andExpect(
                                header().string(
                                                "Content-Disposition",
                                                "attachment; filename=\"Labels_"
                                                        + today
                                                        + ".xlsx\""))
                        .andReturn()
                        .getResponse()
                        .getContentAsByteArray();

        try (XSSFWorkbook wb = LabelFiles.open(file)) {
            assertThat(LabelFiles.sheetNames(wb)).containsExactly(codes);
        }
    }

    /** LB-03 + dữ liệu của đơn và kho lấy đúng cột; ngày tạo đổi sang giờ VN (17:05Z → 00:05). */
    @Test
    void labelShowsTheDataOfItsOrder() throws Exception {
        byte[] file = export(code(1), code(2)).andReturn().getResponse().getContentAsByteArray();
        try (XSSFWorkbook wb = LabelFiles.open(file)) {
            XSSFSheet s = wb.getSheet(code(2));
            assertThat(LabelFiles.text(s, "B6")).isEqualTo("BNH 2");
            assertThat(LabelFiles.text(s, "B7")).isEqualTo("Số 2 đường Ví Dụ");
            assertThat(LabelFiles.text(s, "B8")).isEqualTo("0000000201");
            assertThat(LabelFiles.text(s, "B11")).isEqualTo("NCC 2");
            assertThat(LabelFiles.text(s, "B12")).isEqualTo("Số 1 đường Ví Dụ");
            assertThat(LabelFiles.text(s, "B13")).isEqualTo("0000000101");
            assertThat(LabelFiles.text(s, "B16")).isEqualTo("K-ND – Kho Nghĩa Đô");
            assertThat(LabelFiles.text(s, "B17")).startsWith("Số 29, đường Nghĩa Đô");
            assertThat(LabelFiles.text(s, "A19")).isEqualTo("Ngày tạo đơn: 01/12/2026 00:05");
            assertThat(LabelFiles.scanCode128(s)).isEqualTo(code(2));
            assertThat(LabelFiles.scanQr(s)).isEqualTo("http://localhost:5173/orders/" + code(2));
        }
    }

    /** LB-04. Trùng mã chỉ tính 1 lần: 12 phần tử nhưng 10 mã khác nhau vẫn hợp lệ. */
    @Test
    void limitCountsDistinctOrders() throws Exception {
        export(codes(1, 11))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SYSS-0002"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("orderCodes"))
                .andExpect(jsonPath("$.errors[0].code").value("SYSS-0010"))
                .andExpect(
                        jsonPath("$.errors[0].message")
                                .value("Giá trị vượt quá quy định 10 đơn hàng"));

        String[] twelve = Arrays.copyOf(codes(1, 10), 12);
        twelve[10] = code(1);
        twelve[11] = " " + code(2) + " ";
        export(twelve).andExpect(status().isOk());
    }

    /** LB-05 và các body sai khác. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            textBlock =
                    """
                    {}                                | SYSS-0011
                    {"orderCodes":null}               | SYSS-0011
                    {"orderCodes":[]}                 | SYSS-0011
                    {"orderCodes":"DH-991231-00001"}  | SYSS-0005
                    """)
    void invalidBody(String body, String error) throws Exception {
        send(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SYSS-0002"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("orderCodes"))
                .andExpect(jsonPath("$.errors[0].code").value(error));
    }

    /** LB-06: response lỗi là JSON, không phải file. */
    @Test
    void unknownOrdersRejectTheWholeExport() throws Exception {
        export(code(1), "DH-991231-99999", "DH-1")
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("SYSS-1100"))
                .andExpect(
                        jsonPath("$.errors[*].field")
                                .value(containsInRelativeOrder("orderCodes[1]", "orderCodes[2]")))
                .andExpect(jsonPath("$.errors.length()").value(2));
    }

    /** LB-07: trạng thái 0 (chưa có kho), 2, 4. */
    @ParameterizedTest
    @ValueSource(ints = {0, 2, 4})
    void wrongStatusRejectsTheWholeExport(int status) throws Exception {
        jdbc.update(
                """
                UPDATE orders SET status = ?, warehouse_id = CASE ? WHEN 0 THEN NULL
                       ELSE warehouse_id END
                 WHERE order_code = ?
                """,
                status,
                status,
                code(3));
        export(code(1), code(3))
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("SYSS-0014"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("orderCodes[1]"))
                .andExpect(
                        jsonPath("$.errors[0].message")
                                .value(
                                        "Đơn hàng không ở trạng thái cho phép xuất nhãn: "
                                                + code(3)));
    }

    /** Xuất nhãn chỉ đọc: đơn, lịch sử và số chỗ kho không đổi. */
    @Test
    void exportChangesNothing() throws Exception {
        List<Map<String, Object>> before = snapshot();
        export(codes(1, 10)).andExpect(status().isOk());
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void requiresToken() throws Exception {
        mvc.perform(
                        post("/api/labels")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body(code(1))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SYSS-0002"));
    }

    private static String code(int n) {
        return "DH-991231-%05d".formatted(n);
    }

    private static String[] codes(int from, int to) {
        return IntStream.rangeClosed(from, to).mapToObj(LabelExportIT::code).toArray(String[]::new);
    }

    private static String body(String... codes) {
        return Arrays.stream(codes)
                .map(c -> '"' + c + '"')
                .collect(Collectors.joining(",", "{\"orderCodes\":[", "]}"));
    }

    private ResultActions export(String... codes) throws Exception {
        return send(body(codes));
    }

    private ResultActions send(String body) throws Exception {
        CurrentUser user = new CurrentUser(2, "user02", "K-MD");
        return mvc.perform(
                post("/api/labels")
                        .with(authentication(new TestingAuthenticationToken(user, null, "USER")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body));
    }

    private List<Map<String, Object>> snapshot() {
        return jdbc.queryForList(
                """
                SELECT md5(string_agg(o::text, ';' ORDER BY id)) AS orders,
                       (SELECT count(*) FROM order_history) AS histories,
                       (SELECT sum(available) FROM warehouse) AS available
                  FROM orders o
                """);
    }
}
