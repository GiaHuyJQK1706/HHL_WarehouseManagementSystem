package com.hhl.wms.security;

/** Tên claim riêng của WMS trong JWT; {@code sub} = username là claim chuẩn. */
public final class JwtClaims {

    /** {@code users.id}. */
    public static final String USER_ID = "uid";

    /** Mã kho đăng nhập (đã chuyển chữ hoa). */
    public static final String WAREHOUSE = "wh";

    private JwtClaims() {}
}
