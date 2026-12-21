package com.hhl.wms.repository;

import com.hhl.wms.common.validation.PartyInput;
import java.sql.Types;
import java.time.OffsetDateTime;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Ghi bảng {@code orders} bằng SQL của thiết kế (Q-CR-2). JDBC thay vì JPA vì cần đúng 1 câu INSERT
 * … RETURNING id, không nạp entity lên chỉ để lưu.
 */
@Repository
public class OrderCommandRepository {

    /** Q-CR-2: đơn mới luôn trạng thái 0, chưa có kho ({@code warehouse_id} mặc định NULL). */
    private static final String INSERT_NEW =
            """
            INSERT INTO orders (order_code, status,
                   supplier_name, supplier_address, supplier_phone, supplier_email,
                   supplier_lat, supplier_lon,
                   receiver_name, receiver_address, receiver_phone, receiver_email,
                   receiver_lat, receiver_lon, created_at, created_by)
            VALUES (:orderCode, 0,
                   :sName, :sAddress, :sPhone, :sEmail, :sLat, :sLon,
                   :rName, :rAddress, :rPhone, :rEmail, :rLat, :rLon, :now, :username)
            RETURNING id
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public OrderCommandRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Thêm 1 đơn trạng thái 0, trả {@code id}. {@code supplier}/{@code receiver} phải là bản đã
     * validate và {@link PartyInput#normalized() chuẩn hóa}.
     */
    public long insertNew(
            String orderCode,
            PartyInput supplier,
            PartyInput receiver,
            OffsetDateTime now,
            String username) {
        MapSqlParameterSource p =
                new MapSqlParameterSource()
                        .addValue("orderCode", orderCode)
                        // Kiểu TIMESTAMPTZ tường minh để pgjdbc giữ nguyên offset +07:00.
                        .addValue("now", now, Types.TIMESTAMP_WITH_TIMEZONE)
                        .addValue("username", username);
        bindParty(p, "s", supplier);
        bindParty(p, "r", receiver);
        Long id = jdbc.queryForObject(INSERT_NEW, p, Long.class);
        if (id == null) {
            throw new IllegalStateException("INSERT orders RETURNING id returned no row");
        }
        return id;
    }

    /**
     * Tọa độ đã được validator kiểm chính xác bằng BigDecimal (±90/±180, ≤ 15 số lẻ); cột là DOUBLE
     * PRECISION nên lưu bằng double, sai số làm tròn chỉ ở chữ số thứ 15–17.
     */
    private static void bindParty(MapSqlParameterSource p, String prefix, PartyInput party) {
        p.addValue(prefix + "Name", party.name())
                .addValue(prefix + "Address", party.address())
                .addValue(prefix + "Phone", party.phone())
                .addValue(prefix + "Email", party.email(), Types.VARCHAR)
                .addValue(prefix + "Lat", Double.parseDouble(party.latitude()))
                .addValue(prefix + "Lon", Double.parseDouble(party.longitude()));
    }
}
