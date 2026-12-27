package com.hhl.wms.dto.order;

import com.hhl.wms.common.Texts;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * API-07 request. Message của constraint là mã SYSS (thiết kế 2.6.6).
 *
 * <p>{@code result} để kiểu chuỗi, không dùng enum: Jackson đổi được số thành enum theo thứ tự khai
 * báo, nên {@code {"result": 0}} sẽ bị hiểu là giao thành công và trả chỗ kho; còn {@code ""} thì
 * báo sai mã (SYSS-0005 thay vì SYSS-0011).
 *
 * <p>Mã lý do không có trong {@code fail_reason} (SYSS-0005) cần tra DB nên kiểm ở service.
 */
public record DeliveryRequest(
        @NotBlank(message = "SYSS-0011")
                @Pattern(regexp = "|" + SUCCESS + "|" + FAILED, message = "SYSS-0005")
                String result,
        String failReasonCode) {

    public static final String SUCCESS = "SUCCESS";
    public static final String FAILED = "FAILED";

    public DeliveryRequest {
        result = Texts.trim(result);
        failReasonCode = Texts.trim(failReasonCode);
    }

    /** Giao thất bại bắt buộc có lý do (NV-06). Lỗi gắn vào field {@code failReasonCode}. */
    @AssertTrue(message = "SYSS-0011")
    public boolean isFailReasonCode() {
        return !failed() || (failReasonCode != null && !failReasonCode.isEmpty());
    }

    public boolean failed() {
        return FAILED.equals(result);
    }
}
