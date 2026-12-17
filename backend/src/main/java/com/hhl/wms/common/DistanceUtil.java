package com.hhl.wms.common;

/** Khoảng cách Haversine giữa 2 tọa độ (BR-03, thiết kế 2.8.4). Kết quả tính bằng km. */
public final class DistanceUtil {

    /** Bán kính Trái Đất (km). */
    public static final double EARTH_RADIUS_KM = 6371;

    private DistanceUtil() {}

    public static double distanceKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a =
                Math.pow(Math.sin(dLat / 2), 2)
                        + Math.cos(Math.toRadians(lat1))
                                * Math.cos(Math.toRadians(lat2))
                                * Math.pow(Math.sin(dLon / 2), 2);
        return 2 * EARTH_RADIUS_KM * Math.asin(Math.sqrt(a));
    }
}
