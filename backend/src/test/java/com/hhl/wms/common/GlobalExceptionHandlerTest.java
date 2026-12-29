package com.hhl.wms.common;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/** Test plan CM-03 → CM-06 và các lỗi input chuẩn của Spring MVC. */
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
    void cm03_validationErrorsReturnAllFieldsWithCodes() throws Exception {
        String body = "{\"name\":\"\",\"phone\":\"012345678901\"}";

        mvc.perform(post("/dummy").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SYSS-0002"))
                .andExpect(jsonPath("$.errors.length()").value(2))
                .andExpect(jsonPath("$.errors[?(@.field=='name')].code").value("SYSS-0011"))
                .andExpect(jsonPath("$.errors[?(@.field=='phone')].code").value("SYSS-0003"));
    }

    /** C-03: tham số sau dấu "|" được đưa vào nội dung SYSS-0010, không lộ ra mã lỗi. */
    @Test
    void constraintMessageCanCarryTheLimit() throws Exception {
        String body = "{\"name\":\"An\",\"codes\":[\"a\",\"b\",\"c\"]}";
        mvc.perform(post("/dummy").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("codes"))
                .andExpect(jsonPath("$.errors[0].code").value("SYSS-0010"))
                .andExpect(jsonPath("$.errors[0].message").value("Giá trị vượt quá quy định 2 mã"));
    }

    @Test
    void cm04_businessExceptionKeepsStatusAndCode() throws Exception {
        mvc.perform(get("/dummy/conflict"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SYSS-1101"))
                .andExpect(jsonPath("$.message").value("Đơn hàng không ở trạng thái xác nhận"));
    }

    @Test
    void cm06_unexpectedErrorHidesDetails() throws Exception {
        mvc.perform(get("/dummy/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("SYSS-0002"))
                .andExpect(jsonPath("$.message").value("Thất bại"))
                .andExpect(jsonPath("$.errors").doesNotExist());
    }

    @Test
    void cm05_uploadTooLargeReturns413WithLimit() throws Exception {
        mvc.perform(get("/dummy/upload"))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.code").value("SYSS-0010"))
                .andExpect(jsonPath("$.message").value("Giá trị vượt quá quy định 5 MB"));
    }

    @Test
    void businessExceptionCanListOffendingItems() throws Exception {
        mvc.perform(get("/dummy/labels"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SYSS-0014"))
                .andExpect(jsonPath("$.errors[0].field").value("orderCodes[1]"))
                .andExpect(jsonPath("$.errors[0].code").value("SYSS-0014"));
    }

    @Test
    void missingParamIsRequiredError() throws Exception {
        mvc.perform(get("/dummy/param"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("page"))
                .andExpect(jsonPath("$.errors[0].code").value("SYSS-0011"));
    }

    @Test
    void wrongParamTypeIsFormatError() throws Exception {
        mvc.perform(get("/dummy/param").param("page", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("page"))
                .andExpect(jsonPath("$.errors[0].code").value("SYSS-0005"));
    }

    @Test
    void wrongJsonFieldTypeReportsThatField() throws Exception {
        mvc.perform(
                        post("/dummy/typed")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"size\":\"abc\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SYSS-0002"))
                .andExpect(jsonPath("$.errors[0].field").value("size"))
                .andExpect(jsonPath("$.errors[0].code").value("SYSS-0005"));
    }

    @Test
    void malformedJsonIsFormatError() throws Exception {
        mvc.perform(post("/dummy").contentType(MediaType.APPLICATION_JSON).content("{oops"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SYSS-0005"));
    }

    @Test
    void springErrorKeepsItsStatus() throws Exception {
        mvc.perform(get("/dummy"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("SYSS-0002"));
    }

    record TypedRequest(Integer size) {}

    record DummyRequest(
            @NotBlank(message = "SYSS-0011") String name,
            @Size(max = 11, message = "SYSS-0003") String phone,
            @Size(max = 2, message = "SYSS-0010|2 mã") List<String> codes) {}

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

        @PostMapping("/dummy/typed")
        ApiResponse<Void> typed(@RequestBody TypedRequest req) {
            return ApiResponse.ok(null);
        }

        @GetMapping("/dummy/param")
        ApiResponse<Integer> param(@RequestParam int page) {
            return ApiResponse.ok(page);
        }

        @GetMapping("/dummy/labels")
        void labels() {
            throw new BusinessException(ErrorCode.SYSS_0014, HttpStatus.CONFLICT)
                    .withErrors(
                            List.of(
                                    new ApiResponse.FieldErrorItem(
                                            "orderCodes[1]", "SYSS-0014", "DH-261207-00002")));
        }

        @GetMapping("/dummy/upload")
        void upload() {
            throw new MaxUploadSizeExceededException(5 * 1024 * 1024);
        }

        @GetMapping("/dummy/boom")
        void boom() {
            throw new IllegalStateException("secret detail");
        }
    }
}
