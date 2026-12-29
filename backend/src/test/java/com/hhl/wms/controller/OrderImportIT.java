package com.hhl.wms.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hhl.wms.TestcontainersConfiguration;
import com.hhl.wms.common.validation.PartyInput;
import com.hhl.wms.dto.order.CreateOrderRequest;
import com.hhl.wms.file.ImportFiles;
import com.hhl.wms.service.ImportOutcome;
import com.hhl.wms.service.ImportService;
import com.hhl.wms.service.OrderService;
import java.io.ByteArrayInputStream;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * API-08/09 trên PostgreSQL thật (test plan IM-06, IM-07, CC-07).
 *
 * <p>Không dùng {@code @Transactional} như các IT khác: cần transaction của {@code ImportService}
 * commit/rollback thật thì mới kiểm được all-or-nothing. Dữ liệu được xóa trước và sau mỗi test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class OrderImportIT {

    private static final String XLSX =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired Clock clock;
    @Autowired ImportService importService;
    @Autowired OrderService orderService;

    private String token;
    private LocalDate today;

    @BeforeEach
    void setUp() throws Exception {
        clean();
        today = LocalDate.now(clock);
        token = login();
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM order_history");
        jdbc.update("DELETE FROM orders");
        jdbc.update("DELETE FROM order_sequence");
    }

    @Test
    void templateIsReturnedUnchanged() throws Exception {
        mvc.perform(get("/api/orders/import/template").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", XLSX))
                .andExpect(
                        header().string(
                                        "Content-Disposition",
                                        "attachment; filename=\"INB_ImportData.xlsx\""))
                .andExpect(content().bytes(ImportFiles.template()));
    }

    @Test
    void im06_saves1000RowsInFileOrderWithHistory() throws Exception {
        upload(ImportFiles.valid(1_000))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SYSS-0001"))
                .andExpect(jsonPath("$.data.totalRows").value(1000))
                .andExpect(jsonPath("$.data.createdCount").value(1000))
                .andExpect(jsonPath("$.data.firstOrderCode").value(code(1)))
                .andExpect(jsonPath("$.data.lastOrderCode").value(code(1000)));

        // Dòng thứ i trong file nhận đúng mã thứ i.
        assertThat(
                        count(
                                """
                                SELECT count(*) FROM orders
                                 WHERE supplier_name = 'NCC ' || right(order_code, 5)::int
                                   AND status = 0 AND warehouse_id IS NULL
                                   AND receiver_email IS NULL AND created_by = 'user01'
                                """))
                .isEqualTo(1000);
        assertThat(
                        count(
                                """
                                SELECT count(*) FROM order_history h JOIN orders o ON o.id = h.order_id
                                 WHERE h.status = 0 AND h.warehouse_id IS NULL
                                   AND h.performed_by = 'user01' AND h.performed_at = o.created_at
                                """))
                .isEqualTo(1000);
    }

    @Test
    void oneBadRowSavesNothingAndReturnsErrorFile() throws Exception {
        byte[] file =
                ImportFiles.edit(
                        ImportFiles.valid(3), s -> s.getRow(3).getCell(3).setCellValue("09a"));

        byte[] body =
                upload(file)
                        .andExpect(status().is(422))
                        .andExpect(header().string("Content-Type", XLSX))
                        .andExpect(
                                header().string(
                                                "Content-Disposition",
                                                "attachment; filename=\"INB_ImportError_"
                                                        + today.format(
                                                                DateTimeFormatter.BASIC_ISO_DATE)
                                                        + ".xlsx\""))
                        .andExpect(header().string("X-Result-Code", "SYSS-0002"))
                        .andExpect(header().string("X-Total-Rows", "3"))
                        .andExpect(header().string("X-Error-Rows", "1"))
                        .andReturn()
                        .getResponse()
                        .getContentAsByteArray();

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(body))) {
            assertThat(wb.getSheetAt(0).getRow(3).getCell(13).getStringCellValue())
                    .isEqualTo("Chuỗi chỉ bao gồm số(SĐT NCC)");
        }
        assertNothingSaved();
    }

    /** Mã của dòng 900 đã tồn tại → vi phạm UNIQUE ở lô thứ 9, sau khi 8 lô trước đã ghi. */
    @Test
    void im07_failureAtRow900RollsBackEverything() throws Exception {
        jdbc.update(
                """
                INSERT INTO orders (order_code, supplier_name, supplier_address, supplier_phone,
                       supplier_lat, supplier_lon, receiver_name, receiver_address, receiver_phone,
                       receiver_lat, receiver_lon, created_at, created_by)
                VALUES (?, 'x', 'x', '1', 0, 0, 'x', 'x', '1', 0, 0, now(), 'it')
                """,
                code(900));

        upload(ImportFiles.valid(1_000))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("SYSS-0002"));

        jdbc.update("DELETE FROM orders WHERE created_by = 'it'");
        assertNothingSaved();
    }

    @Test
    void dailyLimitRollsBackEverything() throws Exception {
        jdbc.update("INSERT INTO order_sequence (seq_date, last_value) VALUES (?, 99998)", today);

        upload(ImportFiles.valid(2))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SYSS-0010"));

        assertThat(count("SELECT count(*) FROM orders")).isZero();
        assertThat(count("SELECT last_value FROM order_sequence")).isEqualTo(99_998);
    }

    /** Tạo đơn tay chen giữa lúc import: mã không trùng, mã của file import vẫn liên tiếp. */
    @Test
    void cc07_importWhileOthersCreateOrders() throws Exception {
        byte[] file = ImportFiles.valid(300);
        PartyInput party = new PartyInput("A", "B", "0912345678", null, "21", "105");
        List<Callable<Object>> jobs = new ArrayList<>();
        jobs.add(() -> importService.importOrders(new ByteArrayInputStream(file), "user01"));
        IntStream.range(0, 20)
                .forEach(i ->
                        jobs.add(() ->
                                orderService.create(new CreateOrderRequest(party, party), "u2")));

        ImportOutcome.Saved saved;
        try (var pool = Executors.newFixedThreadPool(5)) {
            List<Future<Object>> results = pool.invokeAll(jobs);
            for (Future<Object> r : results) {
                r.get(); // ném lỗi nếu có request thất bại
            }
            saved = (ImportOutcome.Saved) results.getFirst().get();
        }

        assertThat(count("SELECT count(DISTINCT order_code) FROM orders")).isEqualTo(320);
        int first = Integer.parseInt(saved.result().firstOrderCode().substring(10));
        assertThat(saved.result().lastOrderCode()).isEqualTo(code(first + 299));
    }

    @Test
    void rejectsMissingOrWrongFile() throws Exception {
        mvc.perform(multipart("/api/orders/import").header("Authorization", bearer()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("file"))
                .andExpect(jsonPath("$.errors[0].code").value("SYSS-0011"));
        upload("", new byte[0])
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("SYSS-0011"));
        upload("don_hang.csv", ImportFiles.valid(1))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SYSS-0012"));
        upload(ImportFiles.template())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SYSS-0012"));
        assertNothingSaved();
    }

    @Test
    void requiresToken() throws Exception {
        mvc.perform(get("/api/orders/import/template")).andExpect(status().isUnauthorized());
        mvc.perform(multipart("/api/orders/import").file(part("a.xlsx", new byte[1])))
                .andExpect(status().isUnauthorized());
    }

    private ResultActions upload(byte[] file) throws Exception {
        return upload("don_hang.XLSX", file);
    }

    private ResultActions upload(String name, byte[] file) throws Exception {
        return mvc.perform(
                multipart("/api/orders/import")
                        .file(part(name, file))
                        .header("Authorization", bearer()));
    }

    private static MockMultipartFile part(String name, byte[] file) {
        return new MockMultipartFile("file", name, XLSX, file);
    }

    private void assertNothingSaved() {
        assertThat(count("SELECT count(*) FROM orders")).isZero();
        assertThat(count("SELECT count(*) FROM order_history")).isZero();
        assertThat(count("SELECT count(*) FROM order_sequence")).isZero();
    }

    private String code(int seq) {
        return "DH-%s-%05d".formatted(today.format(DateTimeFormatter.ofPattern("yyMMdd")), seq);
    }

    private long count(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    private String bearer() {
        return "Bearer " + token;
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
}
