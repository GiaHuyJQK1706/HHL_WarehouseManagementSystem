package com.hhl.wms.service;

import com.hhl.wms.dto.order.ImportResult;

/**
 * Kết quả của 1 lần import đọc được file. Có dòng lỗi là kết quả bình thường của nghiệp vụ (phải
 * trả file), không phải exception; {@code sealed} buộc controller xử lý đủ 2 trường hợp.
 */
public sealed interface ImportOutcome {

    /** Mọi dòng hợp lệ và đã lưu. */
    record Saved(ImportResult result) implements ImportOutcome {}

    /** Có ít nhất 1 dòng lỗi, không đơn nào được lưu. {@code file} là file lỗi trả về. */
    record Rejected(String fileName, byte[] file, int totalRows, int errorRows)
            implements ImportOutcome {}
}
