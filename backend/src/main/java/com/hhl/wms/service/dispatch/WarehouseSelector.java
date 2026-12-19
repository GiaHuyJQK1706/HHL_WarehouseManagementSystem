package com.hhl.wms.service.dispatch;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Thuật toán chọn kho (thiết kế 2.8.4, BR-02, BR-03, BR-07). Hàm thuần: không gọi DB, không phụ
 * thuộc Spring; {@code DispatchService} lo đọc/ghi DB và transaction.
 */
public final class WarehouseSelector {

    /** Bán kính Trái Đất (km). */
    static final double EARTH_RADIUS_KM = 6371.0;

    public record Warehouse(long id, String code, double lat, double lon, int available) {}

    public record Order(long id, String code, double lat, double lon) {}

    public record Assignment(Order order, Warehouse warehouse, double distanceKm) {}

    /**
     * Kết quả một lượt chọn kho. {@code reservedByWarehouse} sắp theo id kho tăng dần (thứ tự khóa
     * kho).
     */
    public record Result(
            List<Assignment> assigned,
            List<Order> skipped,
            Map<Long, Integer> reservedByWarehouse) {}

    private WarehouseSelector() {}

    /** Khoảng cách Haversine giữa 2 tọa độ, đơn vị km. */
    public static double distanceKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a =
                Math.pow(Math.sin(dLat / 2), 2)
                        + Math.cos(Math.toRadians(lat1))
                                * Math.cos(Math.toRadians(lat2))
                                * Math.pow(Math.sin(dLon / 2), 2);
        // min(1, a): chặn sai số làm tròn đẩy a lên quá 1
        return 2 * EARTH_RADIUS_KM * Math.asin(Math.sqrt(Math.min(1.0, a)));
    }

    /**
     * Chọn kho gần nhất còn chỗ cho từng đơn.
     *
     * @param orders đã sắp xếp theo created_at, id
     * @param warehouses snapshot sức chứa còn trống đầu lượt
     */
    public static Result select(List<Order> orders, List<Warehouse> warehouses) {
        Map<Long, Integer> free = new HashMap<>();
        warehouses.forEach(w -> free.put(w.id(), w.available()));
        Map<Long, Integer> reserved = new TreeMap<>();
        List<Assignment> assigned = new ArrayList<>();
        List<Order> skipped = new ArrayList<>();
        for (Order o : orders) {
            Warehouse best = null;
            double bestDist = Double.MAX_VALUE;
            for (Warehouse w : warehouses) {
                if (free.get(w.id()) <= 0) {
                    continue; // BR-02
                }
                double d = distanceKm(o.lat(), o.lon(), w.lat(), w.lon());
                if (d < bestDist || (d == bestDist && w.code().compareTo(best.code()) < 0)) {
                    best = w; // BR-03: gần nhất, bằng nhau thì mã kho nhỏ hơn
                    bestDist = d;
                }
            }
            if (best == null) {
                skipped.add(o); // BR-07
                continue;
            }
            free.merge(best.id(), -1, Integer::sum);
            reserved.merge(best.id(), 1, Integer::sum);
            assigned.add(new Assignment(o, best, bestDist));
        }
        return new Result(assigned, skipped, reserved);
    }
}
