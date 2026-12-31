package com.hhl.wms.service.mail;

/**
 * Đơn được hoàn trong 1 lượt BATCH-02: đủ dữ liệu để cập nhật DB và soạn 2 mail, nên khi gửi mail
 * không phải đọc lại DB. Email có thể {@code null} vì không bắt buộc nhập.
 */
public record ReturnedOrder(
        long id,
        String orderCode,
        long warehouseId,
        String warehouseCode,
        int failCount,
        Party supplier,
        Party receiver) {

    public record Party(String name, String address, String email) {}
}
