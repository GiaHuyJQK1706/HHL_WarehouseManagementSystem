package com.hhl.wms.common;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Test plan CM-04, CM-05, CM-07. */
class GlobalExceptionHandlerTest {

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc =
                MockMvcBuilders.standaloneSetup(new DummyController())
                        .setControllerAdvice(new GlobalExceptionHandler())
                        .build();
    }

    @Test
    void validationErrorsReturnAllFieldsWithCodes() throws Exception {
        String body = "{\"name\":\"\",\"phone\":\"012345678901\"}";

        mvc.perform(post("/dummy").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SYSS-0002"))
                .andExpect(jsonPath("$.errors.length()").value(2))
                .andExpect(jsonPath("$.errors[?(@.field=='name')].code").value("SYSS-0011"))
                .andExpect(jsonPath("$.errors[?(@.field=='phone')].code").value("SYSS-0003"));
    }

    @Test
    void businessExceptionKeepsStatusAndCode() throws Exception {
        mvc.perform(get("/dummy/conflict"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SYSS-1101"))
                .andExpect(jsonPath("$.message").value("Đơn hàng không ở trạng thái xác nhận"));
    }

    @Test
    void unexpectedErrorHidesDetails() throws Exception {
        mvc.perform(get("/dummy/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("SYSS-0002"))
                .andExpect(jsonPath("$.message").value("Thất bại"))
                .andExpect(jsonPath("$.errors").doesNotExist());
    }

    record DummyRequest(
            @NotBlank(message = "SYSS-0011") String name,
            @Size(max = 11, message = "SYSS-0003") String phone) {}

    @RestController
    static class DummyController {

        @PostMapping("/dummy")
        ApiResponse<Void> create(@Valid @RequestBody DummyRequest req) {
            return ApiResponse.ok(null);
        }

        @GetMapping("/dummy/conflict")
        void conflict() {
            throw new BusinessException(ErrorCode.SYSS_1101, HttpStatus.CONFLICT);
        }

        @GetMapping("/dummy/boom")
        void boom() {
            throw new IllegalStateException("secret detail");
        }
    }
}
