package com.hhl.wms.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hhl.wms.TestcontainersConfiguration;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Map;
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
import org.springframework.transaction.annotation.Transactional;

/**
 * API-05 tạo đơn trên PostgreSQL thật: mã đơn, dữ liệu lưu, lịch sử, lỗi field và giới hạn ngày.
 *
 * <p>{@code @Transactional}: request MockMvc chạy cùng thread nên join transaction của test, mọi
 * thứ (kể cả số thứ tự trong {@code order_sequence}) rollback sau mỗi test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class OrderCreateIT {

    private static final String VALID =
            """
            { "supplier": { "name": "  NCC Ví Dụ C ", "address": "Số 5 đường Ví Dụ, tỉnh Không Có Thật",
                            "phone": "0000000103", "email": "ncc-c@example.com",
                            "latitude": 21.0133, "longitude": 105.8133 },
              "receiver": { "name": "BNH Ví Dụ C", "address": "Số 6 đường Ví Dụ, tỉnh Không Có Thật",
                            "phone": "0000000203", "email": " ",
                            "latitude": "-90.000000000000000", "longitude": 180 } }
            """;

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired Clock clock;

    private String token;
    private String todayCode;

    @BeforeEach
    void setUp() throws Exception {
        token = login();
        todayCode = LocalDate.now(clock).format(DateTimeFormatter.ofPattern("yyMMdd"));
    }

    @Test
    void createsNewOrderWithHistory() throws Exception {
        String body =
                create(VALID)
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.code").value("SYSS-0001"))
                        .andExpect(
                                jsonPath("$.data.orderCode")
                                        .value(matchesPattern("DH-" + todayCode + "-\\d{5}")))
                        .andExpect(
                                jsonPath("$.data.createdAt").value(matchesPattern(".*\\+07:00$")))
                        .andExpect(jsonPath("$.data.status").value(0))
                        .andExpect(jsonPath("$.data.statusName").value("Đơn hàng mới"))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        String code = body.replaceAll(".*\"orderCode\":\"([^\"]+)\".*", "$1");

        Map<String, Object> row =
                jdbc.queryForMap("SELECT * FROM orders WHERE order_code = ?", code);
        assertThat(((Number) row.get("status")).intValue()).isZero();
        assertThat(row.get("warehouse_id")).isNull();
        assertThat(row.get("created_by")).isEqualTo("user01");
        // Lưu bản đã trim; email chỉ có khoảng trắng → NULL.
        assertThat(row.get("supplier_name")).isEqualTo("NCC Ví Dụ C");
        assertThat(row.get("receiver_email")).isNull();
        assertThat(row.get("receiver_lat")).isEqualTo(-90.0);
        assertThat(row.get("receiver_lon")).isEqualTo(180.0);

        Map<String, Object> history =
                jdbc.queryForMap(
                        """
                        SELECT h.status, h.warehouse_id, h.performed_by,
                               h.performed_at = o.created_at AS same_time
                          FROM order_history h JOIN orders o ON o.id = h.order_id
                         WHERE o.order_code = ?
                        """,
                        code);
        assertThat(((Number) history.get("status")).intValue()).isZero();
        assertThat(history.get("warehouse_id")).isNull();
        assertThat(history.get("performed_by")).isEqualTo("user01");
        assertThat(history.get("same_time")).isEqualTo(true);

        // Đơn mới đứng đầu danh sách (flow SCR-03 → SCR-02).
        mvc.perform(get("/api/orders").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.data.items[0].orderCode").value(code));
    }

    @Test
    void consecutiveOrdersGetConsecutiveNumbers() throws Exception {
        int first = seq(create(VALID));
        int second = seq(create(VALID));
        assertThat(second).isEqualTo(first + 1);
    }

    @Test
    void invalidBodyReturnsEveryFieldErrorAndSavesNothing() throws Exception {
        long before = count();
        create(
                        """
                        { "supplier": { "name": "", "address": "a", "phone": "09a",
                                        "email": "x@y", "latitude": 90.000000000000001,
                                        "longitude": "abc" },
                          "receiver": { "name": "B", "address": "b", "phone": "012345678901",
                                        "latitude": -91, "longitude": 181 } }
                        """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SYSS-0002"))
                .andExpect(jsonPath("$.errors.length()").value(8))
                .andExpect(err("supplier.name", "SYSS-0011"))
                .andExpect(err("supplier.phone", "SYSS-0004"))
                .andExpect(err("supplier.email", "SYSS-0005"))
                .andExpect(err("supplier.latitude", "SYSS-0007"))
                .andExpect(err("supplier.longitude", "SYSS-0005"))
                .andExpect(err("receiver.phone", "SYSS-0003"))
                .andExpect(err("receiver.latitude", "SYSS-0006"))
                .andExpect(err("receiver.longitude", "SYSS-0007"));
        assertThat(count()).isEqualTo(before);
    }

    @Test
    void missingPartyIsRequired() throws Exception {
        create("{ \"supplier\": null }")
                .andExpect(status().isBadRequest())
                .andExpect(err("supplier.name", "SYSS-0011"))
                .andExpect(err("receiver.latitude", "SYSS-0011"));
    }

    @Test
    void dailyLimitIsSyss0010() throws Exception {
        jdbc.update(
                "INSERT INTO order_sequence (seq_date, last_value) VALUES (?, 99999)"
                        + " ON CONFLICT (seq_date) DO UPDATE SET last_value = 99999",
                LocalDate.now(clock));
        create(VALID)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SYSS-0010"))
                .andExpect(
                        jsonPath("$.message")
                                .value("Giá trị vượt quá quy định 99999 đơn hàng/ngày"));
    }

    @Test
    void requiresToken() throws Exception {
        mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isUnauthorized());
    }

    private ResultActions create(String json) throws Exception {
        return mvc.perform(
                post("/api/orders")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json));
    }

    private static org.springframework.test.web.servlet.ResultMatcher err(
            String field, String code) {
        return jsonPath("$.errors[?(@.field=='" + field + "')].code").value(code);
    }

    private static int seq(ResultActions result) throws Exception {
        String body = result.andReturn().getResponse().getContentAsString();
        return Integer.parseInt(body.replaceAll(".*\"orderCode\":\"DH-\\d{6}-(\\d{5})\".*", "$1"));
    }

    private long count() {
        return jdbc.queryForObject("SELECT count(*) FROM orders", Long.class);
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
