package com.hhl.wms.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class OrderStatusTest {

    @Test
    void onlyStoredOrFailedCanConfirmDelivery() {
        assertThat(OrderStatus.STORED.canConfirmDelivery()).isTrue();
        assertThat(OrderStatus.FAILED.canConfirmDelivery()).isTrue();
        assertThat(OrderStatus.NEW.canConfirmDelivery()).isFalse();
        assertThat(OrderStatus.DELIVERED.canConfirmDelivery()).isFalse();
        assertThat(OrderStatus.RETURNED.canConfirmDelivery()).isFalse();
    }

    /** Q-11: chỉ in nhãn đơn trạng thái 1 và 3. */
    @Test
    void onlyStoredOrFailedCanPrintLabel() {
        assertThat(OrderStatus.values())
                .filteredOn(OrderStatus::canPrintLabel)
                .containsExactly(OrderStatus.STORED, OrderStatus.FAILED);
    }

    @Test
    void converterRoundTripsSmallint() {
        OrderStatusConverter converter = new OrderStatusConverter();

        assertThat(converter.convertToDatabaseColumn(OrderStatus.FAILED)).isEqualTo((short) 3);
        assertThat(converter.convertToEntityAttribute((short) 4)).isEqualTo(OrderStatus.RETURNED);
        assertThatThrownBy(() -> OrderStatus.of((short) 9))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
