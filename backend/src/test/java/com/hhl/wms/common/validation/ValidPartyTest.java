package com.hhl.wms.common.validation;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hhl.wms.common.ApiResponse;
import com.hhl.wms.common.GlobalExceptionHandler;
import jakarta.validation.Valid;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@link ValidParty} qua Spring MVC thật: lỗi gắn đúng đường dẫn JSON {@code supplier.x} / {@code
 * receiver.x}, tọa độ gửi dạng số JSON vẫn được kiểm tra chính xác.
 */
class ValidPartyTest {

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc =
                MockMvcBuilders.standaloneSetup(new DummyController())
                        .setControllerAdvice(new GlobalExceptionHandler())
                        .build();
    }

    @Test
    void validRequestWithNumericCoordinatesPasses() throws Exception {
        String body =
                """
                { "supplier": { "name": "Cty May Hà Nội", "address": "12 Láng Hạ", "phone": "0912345678",
                                "email": "lienhe@mayhn.vn", "latitude": 21.0133, "longitude": 105.8133 },
                  "receiver": { "name": "Nguyễn Văn An", "address": "45 Cầu Giấy", "phone": "0987654321",
                                "email": null, "latitude": -90.000000000000000, "longitude": 180 } }
                """;

        mvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SYSS-0001"));
    }

    @Test
    void returnsEveryErrorWithJsonPath() throws Exception {
        // Số JSON 90.000000000000001 sẽ thành 90.0 nếu parse double; ở đây phải báo SYSS-0007.
        String body =
                """
                { "supplier": { "name": "", "address": "12 Láng Hạ", "phone": "09a1234567",
                                "latitude": 90.000000000000001, "longitude": "abc" },
                  "receiver": null }
                """;

        mvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SYSS-0002"))
                .andExpect(jsonPath("$.errors.length()").value(9))
                .andExpect(
                        jsonPath("$.errors[?(@.field=='supplier.name')].code").value("SYSS-0011"))
                .andExpect(
                        jsonPath("$.errors[?(@.field=='supplier.phone')].code").value("SYSS-0004"))
                .andExpect(
                        jsonPath("$.errors[?(@.field=='supplier.latitude')].code")
                                .value("SYSS-0007"))
                .andExpect(
                        jsonPath("$.errors[?(@.field=='supplier.longitude')].code")
                                .value("SYSS-0005"))
                .andExpect(
                        jsonPath("$.errors[?(@.field=='receiver.name')].code").value("SYSS-0011"))
                .andExpect(
                        jsonPath("$.errors[?(@.field=='receiver.longitude')].message")
                                .value("Thông tin bắt buộc nhập"));
    }

    record DummyOrderRequest(@ValidParty PartyInput supplier, @ValidParty PartyInput receiver) {}

    @RestController
    static class DummyController {

        @PostMapping("/orders")
        ApiResponse<Void> create(@Valid @RequestBody DummyOrderRequest req) {
            return ApiResponse.ok(null);
        }
    }
}
