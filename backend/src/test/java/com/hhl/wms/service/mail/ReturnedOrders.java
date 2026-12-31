package com.hhl.wms.service.mail;

import com.hhl.wms.service.mail.ReturnedOrder.Party;

/** Đơn mẫu cho test mail hoàn hàng. */
public final class ReturnedOrders {

    private ReturnedOrders() {}

    public static ReturnedOrder order(int n, String receiverEmail, String supplierEmail) {
        return order(n, 3, 7, "K-MD", receiverEmail, supplierEmail);
    }

    public static ReturnedOrder order(
            int n,
            int failCount,
            long warehouseId,
            String warehouseCode,
            String receiverEmail,
            String supplierEmail) {
        return new ReturnedOrder(
                n,
                "DH-261204-%05d".formatted(n),
                warehouseId,
                warehouseCode,
                failCount,
                new Party("Shop XYZ", "20 Hoàng Quốc Việt, Cầu Giấy", supplierEmail),
                new Party("Lê Văn Cường", "10 Nghĩa Tân, Cầu Giấy", receiverEmail));
    }
}
