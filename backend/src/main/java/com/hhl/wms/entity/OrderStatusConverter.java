package com.hhl.wms.entity;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/** Ánh xạ {@link OrderStatus} ↔ SMALLINT cho JPA. */
@Converter(autoApply = true)
public class OrderStatusConverter implements AttributeConverter<OrderStatus, Short> {

    @Override
    public Short convertToDatabaseColumn(OrderStatus status) {
        return status == null ? null : status.value();
    }

    @Override
    public OrderStatus convertToEntityAttribute(Short value) {
        return value == null ? null : OrderStatus.of(value);
    }
}
