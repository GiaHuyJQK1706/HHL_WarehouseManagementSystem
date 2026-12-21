package com.hhl.wms.dto.master;

/** API-02: 1 kho. {@code available} đọc trực tiếp DB nên luôn là số chỗ trống hiện tại. */
public record WarehouseDto(
        String code,
        String name,
        String address,
        double latitude,
        double longitude,
        int capacity,
        int available) {}
