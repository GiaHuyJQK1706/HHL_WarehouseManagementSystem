package com.hhl.wms.dto.auth;

import java.util.List;

/** API-01 response {@code data}. */
public record LoginResponse(
        String accessToken,
        String tokenType,
        long expiresIn,
        UserInfo user,
        WarehouseInfo warehouse,
        List<String> managedWarehouseCodes) {

    public record UserInfo(String username, String fullName) {}

    public record WarehouseInfo(String code, String name) {}
}
