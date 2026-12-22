package com.hhl.wms.repository;

import com.hhl.wms.common.validation.PartyInput;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Repository;

/**
 * Ghi bảng {@code orders} bằng SQL của thiết kế (Q-CR-2).
 *
 * <p>JDBC thay vì JPA: khóa chính {@code IDENTITY} làm Hibernate tắt batch, import 1.000 dòng sẽ
 * thành 1.000 câu INSERT riêng.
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
            """;

    /** Số dòng mỗi lô khi import (thiết kế 2.7.4 bước 5). */
    private static final int BATCH_SIZE = 100;

    /**
     * Đơn sắp lưu. {@code supplier}/{@code receiver} phải là bản đã validate và {@link
     * PartyInput#normalized() chuẩn hóa}.
     */
    public record NewOrder(String orderCode, PartyInput supplier, PartyInput receiver) {}

    private final NamedParameterJdbcTemplate jdbc;

    public OrderCommandRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Thêm 1 đơn trạng thái 0, trả {@code id}. */
    public long insertNew(NewOrder order, OffsetDateTime now, String username) {
        Long id =
                jdbc.queryForObject(
                        INSERT_NEW + " RETURNING id", params(order, now, username), Long.class);
        if (id == null) {
            throw new IllegalStateException("INSERT orders RETURNING id returned no row");
        }
        return id;
    }

    /**
     * Thêm nhiều đơn theo lô 100 (import). Không trả id: có {@code RETURNING} thì driver không gộp
     * được lô thành 1 câu INSERT nhiều dòng ({@code reWriteBatchedInserts}), và lịch sử tìm đơn
     * theo mã (Q-IM-1) nên không cần id.
     */
    public void insertAll(List<NewOrder> orders, OffsetDateTime now, String username) {
        for (int from = 0; from < orders.size(); from += BATCH_SIZE) {
            List<NewOrder> batch = orders.subList(from, Math.min(from + BATCH_SIZE, orders.size()));
            jdbc.batchUpdate(
                    INSERT_NEW,
                    batch.stream()
                            .map(o -> params(o, now, username))
                            .toArray(SqlParameterSource[]::new));
        }
    }

    private static MapSqlParameterSource params(
            NewOrder order, OffsetDateTime now, String username) {
        MapSqlParameterSource p =
                new MapSqlParameterSource()
                        .addValue("orderCode", order.orderCode())
                        // Kiểu TIMESTAMPTZ tường minh để pgjdbc giữ nguyên offset +07:00.
                        .addValue("now", now, Types.TIMESTAMP_WITH_TIMEZONE)
                        .addValue("username", username);
        bindParty(p, "s", order.supplier());
        bindParty(p, "r", order.receiver());
        return p;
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
