package com.hhl.wms.common.validation;

import com.hhl.wms.common.ApiResponse.FieldErrorItem;
import com.hhl.wms.common.ErrorCode;

/**
 * 1 lỗi validate của đơn. Cùng một lỗi được trình bày 2 kiểu:
 *
 * <ul>
 *   <li>API-05: {@link #path()} = {@code supplier.phone} trong {@code errors[]};
 *   <li>Import: {@link #columnLabel()} = {@code SĐT NCC}, đúng tên cột ở dòng tiêu đề file mẫu, để
 *       ghép cột "Thông tin lỗi".
 * </ul>
 */
public record OrderFieldError(PartyRole role, PartyField field, ErrorCode code) {

    public String path() {
        return role.jsonName() + "." + field.jsonName();
    }

    public String columnLabel() {
        return field.label() + " " + role.label();
    }

    public FieldErrorItem toItem() {
        return new FieldErrorItem(path(), code.code(), code.message());
    }
}
