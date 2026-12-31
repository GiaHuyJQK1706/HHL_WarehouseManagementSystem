package com.hhl.wms.service.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hhl.wms.service.mail.ReturnedOrder.Party;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** RT-01 → RT-03: nội dung 2 mail đúng nguyên văn SRS trang 15–16. */
class MailTemplateRendererTest {

    private final MailTemplateRenderer renderer = new MailTemplateRenderer();

    @Test
    void rt01_receiverMailIsVerbatimSrs() {
        Mail mail =
                renderer.render(
                        ReturnedOrders.order(1, "cuong@example.vn", "xyz@example.vn"),
                        MailKind.RECEIVER);

        assertThat(mail)
                .isEqualTo(
                        new Mail(
                                "cuong@example.vn",
                                "[WMS] Thông báo hoàn trả đơn hàng DH-261204-00001",
                                """
                                Xin chào Lê Văn Cường, bạn có đơn hàng từ
                                Mã đơn: DH-261204-00001
                                Người gửi: Shop XYZ
                                Địa chỉ gửi: 20 Hoàng Quốc Việt, Cầu Giấy
                                Do đã quá 3 lần thực hiện giao hàng không thành công. Đơn hàng của bạn sẽ được hoàn trả về người gửi hàng.
                                Trân trọng cảm ơn.\
                                """));
    }

    @Test
    void rt02_supplierMailIsVerbatimSrs() {
        Mail mail =
                renderer.render(
                        ReturnedOrders.order(1, "cuong@example.vn", "xyz@example.vn"),
                        MailKind.SUPPLIER);

        assertThat(mail)
                .isEqualTo(
                        new Mail(
                                "xyz@example.vn",
                                "[WMS] Thông báo hoàn trả đơn hàng DH-261204-00001",
                                """
                                Xin chào Shop XYZ, bạn có đơn hàng từ
                                Mã đơn: DH-261204-00001
                                Người nhận: Lê Văn Cường
                                Địa chỉ nhận: 10 Nghĩa Tân, Cầu Giấy
                                Do đã quá 3 lần thực hiện giao hàng không thành công. Đơn hàng của bạn sẽ được hoàn trả về người gửi hàng.
                                Trân trọng cảm ơn.\
                                """));
    }

    /** Tên khách nhập tự do: ký tự đặc biệt của regex và cả {{...}} đều phải in nguyên văn. */
    @Test
    void rt03_specialCharactersInDataAreKeptAsIs() {
        ReturnedOrder order =
                new ReturnedOrder(
                        1,
                        "DH-1",
                        7,
                        "K-MD",
                        4,
                        new Party("A$1\\B {{orderCode}}", "x", "a@example.vn"),
                        new Party("C", "y", "c@example.vn"));

        assertThat(renderer.render(order, MailKind.SUPPLIER).body())
                .startsWith("Xin chào A$1\\B {{orderCode}}, bạn")
                .contains("quá 4 lần");
    }

    @Test
    void unknownPlaceholderIsAnError() {
        assertThatThrownBy(() -> MailTemplateRenderer.fill("Chào {{nmae}}", Map.of("name", "A")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("{{nmae}}");
    }
}
