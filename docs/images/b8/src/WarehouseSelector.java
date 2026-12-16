import java.util.*;

/** Chọn kho cho 1 lượt điều phối (BR-02, BR-03, BR-07). Thuần Java, không truy cập DB → dễ unit test. */
public final class WarehouseSelector {
    public record Warehouse(long id, String code, double lat, double lon, int available) {}
    public record Order(long id, String code, double lat, double lon) {}
    public record Assignment(Order order, Warehouse warehouse, double distanceKm) {}
    public record Result(List<Assignment> assigned, List<Order> skipped, Map<Long, Integer> reservedByWarehouse) {}

    static final double EARTH_RADIUS_KM = 6371.0;

    /** Haversine, kết quả km. */
    public static double distanceKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.pow(Math.sin(dLat / 2), 2)
                 + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.pow(Math.sin(dLon / 2), 2);
        return 2 * EARTH_RADIUS_KM * Math.asin(Math.sqrt(Math.min(1.0, a)));
    }

    /** orders đã sắp xếp created_at, id tăng dần; warehouses = snapshot available đầu lượt. */
    public static Result select(List<Order> orders, List<Warehouse> warehouses) {
        Map<Long, Integer> free = new HashMap<>();
        warehouses.forEach(w -> free.put(w.id(), w.available()));
        Map<Long, Integer> reserved = new TreeMap<>();            // id tăng dần → thứ tự khóa kho cố định
        List<Assignment> assigned = new ArrayList<>();
        List<Order> skipped = new ArrayList<>();
        for (Order o : orders) {
            Warehouse best = null;
            double bestDist = Double.MAX_VALUE;
            for (Warehouse w : warehouses) {
                if (free.get(w.id()) <= 0) continue;                                   // BR-02
                double d = distanceKm(o.lat(), o.lon(), w.lat(), w.lon());
                if (d < bestDist || (d == bestDist && w.code().compareTo(best.code()) < 0)) { // BR-03
                    best = w; bestDist = d;
                }
            }
            if (best == null) { skipped.add(o); continue; }                           // BR-07
            free.merge(best.id(), -1, Integer::sum);
            reserved.merge(best.id(), 1, Integer::sum);
            assigned.add(new Assignment(o, best, bestDist));
        }
        return new Result(assigned, skipped, reserved);
    }
}
