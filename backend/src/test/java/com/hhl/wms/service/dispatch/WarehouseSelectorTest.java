package com.hhl.wms.service.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.hhl.wms.service.dispatch.WarehouseSelector.Order;
import com.hhl.wms.service.dispatch.WarehouseSelector.Result;
import com.hhl.wms.service.dispatch.WarehouseSelector.Warehouse;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Test plan CM-01 và thuật toán chọn kho 2.8.4. Tọa độ lấy từ V2__seed_master_data.sql. */
class WarehouseSelectorTest {

    private static final double TTT_LAT = 21.027661501460578;
    private static final double TTT_LON = 105.78492171249927;
    private static final double SS_LAT = 21.270158427648912;
    private static final double SS_LON = 105.85541352650213;

    @Test
    void distanceFromTonThatThuyetToSocSonIsAbout28Km() {
        assertThat(WarehouseSelector.distanceKm(TTT_LAT, TTT_LON, SS_LAT, SS_LON))
                .isCloseTo(27.9, within(0.1));
    }

    @Test
    void samePointIsZero() {
        assertThat(WarehouseSelector.distanceKm(TTT_LAT, TTT_LON, TTT_LAT, TTT_LON)).isZero();
    }

    @Test
    void antipodalPointsDoNotProduceNaN() {
        assertThat(WarehouseSelector.distanceKm(0, 0, 0, 180))
                .isCloseTo(Math.PI * WarehouseSelector.EARTH_RADIUS_KM, within(0.001));
    }

    @Test
    void picksNearestWarehouseWithFreeCapacity() {
        Warehouse near = new Warehouse(1, "K01", TTT_LAT, TTT_LON, 1);
        Warehouse far = new Warehouse(2, "K02", SS_LAT, SS_LON, 5);
        Order o1 = new Order(10, "DH-1", TTT_LAT, TTT_LON);
        Order o2 = new Order(11, "DH-2", TTT_LAT, TTT_LON);

        Result r = WarehouseSelector.select(List.of(o1, o2), List.of(far, near));

        assertThat(r.assigned())
                .extracting(a -> a.warehouse().code())
                .containsExactly("K01", "K02");
        assertThat(r.skipped()).isEmpty();
        assertThat(r.reservedByWarehouse()).containsExactly(Map.entry(1L, 1), Map.entry(2L, 1));
    }

    @Test
    void tieOnDistanceGoesToSmallerCode() {
        Warehouse b = new Warehouse(1, "K02", TTT_LAT, TTT_LON, 1);
        Warehouse a = new Warehouse(2, "K01", TTT_LAT, TTT_LON, 1);

        Result r =
                WarehouseSelector.select(
                        List.of(new Order(10, "DH-1", SS_LAT, SS_LON)), List.of(b, a));

        assertThat(r.assigned().getFirst().warehouse().code()).isEqualTo("K01");
    }

    @Test
    void orderIsSkippedWhenNoWarehouseHasCapacity() {
        Warehouse full = new Warehouse(1, "K01", TTT_LAT, TTT_LON, 0);
        Order o = new Order(10, "DH-1", TTT_LAT, TTT_LON);

        Result r = WarehouseSelector.select(List.of(o), List.of(full));

        assertThat(r.assigned()).isEmpty();
        assertThat(r.skipped()).containsExactly(o);
        assertThat(r.reservedByWarehouse()).isEmpty();
    }
}
