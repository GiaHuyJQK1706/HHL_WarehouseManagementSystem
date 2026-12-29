package com.hhl.wms.controller;

import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hhl.wms.TestcontainersConfiguration;
import java.time.OffsetDateTime;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * API-04 danh sách đơn + API-02/03 master data trên PostgreSQL thật (test plan IT API-01..05,
 * AU-03, AU-10).
 *
 * <p>{@code @Transactional}: MockMvc chạy cùng thread nên request thấy dữ liệu test, và mọi thứ
 * rollback sau mỗi test. Đơn test tạo năm 2099 để luôn đứng đầu danh sách "mới nhất trước" dù DB đã
 * có đơn khác.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class OrderListIT {

    /** 12 đơn: DH-991231-00001 (cũ nhất) … 00012 (mới nhất), cách nhau 1 phút. */
    private static final OffsetDateTime BASE = OffsetDateTime.parse("2099-12-31T08:00:00+07:00");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private String token;

    @BeforeEach
    void seed() throws Exception {
        for (int i = 1; i <= 12; i++) {
            // 1-4 Mới (chưa kho), 5-8 Lưu kho K-MD, 9-10 Giao thất bại K-SS, 11-12 Hoàn K-TTT.
            int status = i <= 4 ? 0 : i <= 8 ? 1 : i <= 10 ? 3 : 4;
            String wh = i <= 4 ? null : i <= 8 ? "K-MD" : i <= 10 ? "K-SS" : "K-TTT";
            insert("DH-991231-%05d".formatted(i), status, wh, "0000100%03d".formatted(i), i);
        }
        token = login();
    }

    @Test
    void api01_noParamsGivesFirstPageOfTenNewestFirst() throws Exception {
        search(get("/api/orders"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SYSS-0001"))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(10))
                .andExpect(jsonPath("$.data.items.length()").value(10))
                .andExpect(jsonPath("$.data.items[0].orderCode").value("DH-991231-00012"))
                .andExpect(jsonPath("$.data.items[1].orderCode").value("DH-991231-00011"))
                // TIMESTAMPTZ trả về theo giờ VN (AD-09).
                .andExpect(
                        jsonPath(
                                "$.data.items[0].createdAt",
                                startsWith("2099-12-31T08:11:00+07:00")))
                .andExpect(jsonPath("$.data.items[0].statusName").value("Hoàn hàng"))
                .andExpect(jsonPath("$.data.items[0].warehouse.code").value("K-TTT"))
                .andExpect(jsonPath("$.data.items[0].receiver.phone").value("0000200012"))
                .andExpect(jsonPath("$.data.items[0].supplier.phone").value("0000100012"));
    }

    @Test
    void api02_partialOrderCodeIgnoresCase() throws Exception {
        search(get("/api/orders").param("orderCode", "dh-991231-0001"))
                .andExpect(jsonPath("$.data.totalItems").value(3))
                .andExpect(
                        jsonPath("$.data.items[*].orderCode")
                                .value(
                                        org.hamcrest.Matchers.contains(
                                                "DH-991231-00012",
                                                "DH-991231-00011",
                                                "DH-991231-00010")));
    }

    @Test
    void api03_partialPhoneMatchesReceiverOrSupplier() throws Exception {
        search(get("/api/orders").param("phone", "0200007"))
                .andExpect(jsonPath("$.data.totalItems").value(1))
                .andExpect(jsonPath("$.data.items[0].orderCode").value("DH-991231-00007"));
        search(get("/api/orders").param("phone", "0100005"))
                .andExpect(jsonPath("$.data.totalItems").value(1))
                .andExpect(jsonPath("$.data.items[0].orderCode").value("DH-991231-00005"));
    }

    @Test
    void api04_filterByStatus() throws Exception {
        search(get("/api/orders").param("orderCode", "DH-991231").param("statuses", "3"))
                .andExpect(jsonPath("$.data.totalItems").value(2))
                .andExpect(
                        jsonPath("$.data.items[*].status")
                                .value(
                                        org.hamcrest.Matchers.everyItem(
                                                org.hamcrest.Matchers.is(3))));
        // Mới (0) chưa có kho → warehouse null.
        search(get("/api/orders").param("orderCode", "DH-991231").param("statuses", "0"))
                .andExpect(jsonPath("$.data.totalItems").value(4))
                .andExpect(jsonPath("$.data.items[0].warehouse").doesNotExist());
    }

    @Test
    void api05_filterByTwoWarehousesCaseInsensitive() throws Exception {
        search(
                        get("/api/orders")
                                .param("orderCode", "DH-991231")
                                .param("warehouseCodes", "k-md", "K-SS"))
                .andExpect(jsonPath("$.data.totalItems").value(6));
    }

    @Test
    void secondPageAndPageSize() throws Exception {
        search(get("/api/orders").param("orderCode", "DH-991231").param("page", "2"))
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.items[0].orderCode").value("DH-991231-00002"));
        search(get("/api/orders").param("orderCode", "DH-991231").param("size", "20"))
                .andExpect(jsonPath("$.data.items.length()").value(12));
        // Trang vượt quá: items rỗng, không lỗi.
        search(get("/api/orders").param("orderCode", "DH-991231").param("page", "9"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(0));
    }

    @Test
    void wildcardCharactersAreLiteral() throws Exception {
        search(get("/api/orders").param("orderCode", "DH_991231"))
                .andExpect(jsonPath("$.data.totalItems").value(0));
        search(get("/api/orders").param("orderCode", "%"))
                .andExpect(jsonPath("$.data.totalItems").value(0));
    }

    @Test
    void invalidParamsReturnFieldErrors() throws Exception {
        search(
                        get("/api/orders")
                                .param("orderCode", "DH-991231-000001")
                                .param("phone", "09a")
                                .param("statuses", "7")
                                .param("page", "0")
                                .param("size", "15"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SYSS-0002"))
                .andExpect(jsonPath("$.errors[?(@.field=='orderCode')].code").value("SYSS-0003"))
                .andExpect(jsonPath("$.errors[?(@.field=='phone')].code").value("SYSS-0004"))
                .andExpect(jsonPath("$.errors[?(@.field=='statuses[0]')].code").value("SYSS-0005"))
                .andExpect(jsonPath("$.errors[?(@.field=='page')].code").value("SYSS-0006"))
                .andExpect(jsonPath("$.errors[?(@.field=='size')].code").value("SYSS-0005"));
    }

    @Test
    void wrongTypeIsFieldError() throws Exception {
        search(get("/api/orders").param("page", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field=='page')].code").value("SYSS-0005"));
    }

    @Test
    void unknownWarehouseCodeIsRejected() throws Exception {
        search(get("/api/orders").param("warehouseCodes", "K-MD", "K-XX"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SYSS-0002"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("warehouseCodes[1]"))
                .andExpect(jsonPath("$.errors[0].code").value("SYSS-0005"));
    }

    /** C-04, F-02 bước 1: trim trước khi kiểm; chuỗi toàn khoảng trắng nghĩa là không lọc. */
    @Test
    void keywordsAreTrimmedBeforeValidation() throws Exception {
        search(get("/api/orders").param("phone", " 0000100002 "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalItems").value(1));
        search(get("/api/orders").param("orderCode", "   DH-991231-00002   "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalItems").value(1));
        search(get("/api/orders").param("phone", "   ")).andExpect(status().isOk());
    }

    @Test
    void nulCharacterIsClientError() throws Exception {
        search(get("/api/orders").param("orderCode", "\0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SYSS-0005"));
    }

    @Test
    void au03_noTokenIs401() throws Exception {
        mvc.perform(get("/api/orders")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/warehouses")).andExpect(status().isUnauthorized());
    }

    @Test
    void masterDataLists() throws Exception {
        search(get("/api/warehouses"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(20))
                .andExpect(jsonPath("$.data[0].code").exists())
                .andExpect(jsonPath("$.data[0].available").isNumber());
        search(get("/api/fail-reasons"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].code").exists())
                .andExpect(jsonPath("$.data[0].description").exists());
    }

    /** AU-10: gọi kèm token lấy từ đăng nhập thật. */
    private ResultActions search(MockHttpServletRequestBuilder req) throws Exception {
        return mvc.perform(req.header("Authorization", "Bearer " + token));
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

    private void insert(String code, int status, String whCode, String supplierPhone, int minute) {
        jdbc.update(
                """
                INSERT INTO orders (order_code, status, warehouse_id,
                       supplier_name, supplier_address, supplier_phone, supplier_lat, supplier_lon,
                       receiver_name, receiver_address, receiver_phone, receiver_lat, receiver_lon,
                       created_at, stored_at, fail_count, created_by)
                VALUES (?, ?, (SELECT id FROM warehouse WHERE code = ?),
                       'NCC', 'Đường Ví Dụ', ?, 21.0, 105.8,
                       'BNH', 'Đường Ví Dụ', ?, 21.0, 105.8,
                       ?, ?, ?, 'it')
                """,
                code,
                status,
                whCode,
                supplierPhone,
                supplierPhone.replace("00001", "00002"),
                BASE.plusMinutes(minute - 1),
                status == 0 ? null : BASE.plusHours(1),
                status >= 3 ? 1 : 0);
    }
}
