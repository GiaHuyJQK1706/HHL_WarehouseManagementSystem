package com.hhl.wms.service.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.hhl.wms.service.dispatch.WarehouseSelector.Order;
import com.hhl.wms.service.dispatch.WarehouseSelector.Result;
import com.hhl.wms.service.dispatch.WarehouseSelector.Warehouse;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;

/** Test plan CM-01 và thuật toán chọn kho 2.8.4. Tọa độ lấy từ V2__seed_master_data.sql. */
class WarehouseSelectorTest {

    private static final double TTT_LAT = 21.027661501460578;
    private static final double TTT_LON = 105.78492171249927;
    private static final double MD_LAT = 21.006967212035708;
    private static final double MD_LON = 105.78155270366291;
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

    /** DS-03 (TC-02): kho gần nhất hết chỗ thì sang kho gần thứ hai, không bỏ qua đơn. */
    @Test
    void ds03_fullNearestWarehouseFallsBackToNext() {
        Warehouse ttt = new Warehouse(1, "K-TTT", TTT_LAT, TTT_LON, 0);
        Warehouse md = new Warehouse(2, "K-MD", MD_LAT, MD_LON, 5);
        Warehouse ss = new Warehouse(3, "K-SS", SS_LAT, SS_LON, 5);

        Result r =
                WarehouseSelector.select(
                        List.of(new Order(10, "DH-1", TTT_LAT, TTT_LON)), List.of(ttt, ss, md));

        assertThat(r.assigned().getFirst().warehouse().code()).isEqualTo("K-MD");
        assertThat(r.assigned().getFirst().distanceKm()).isCloseTo(2.33, within(0.01));
    }

    /** DS-07 (TC-06): đơn đến trước được chỗ, đơn sau bị bỏ qua, không kho nào âm. */
    @Test
    void ds07_hundredOrdersWithThirtyFreeSlots() {
        List<Warehouse> warehouses =
                List.of(
                        new Warehouse(2, "K-MD", MD_LAT, MD_LON, 10),
                        new Warehouse(3, "K-SS", SS_LAT, SS_LON, 15),
                        new Warehouse(1, "K-TTT", TTT_LAT, TTT_LON, 5));
        List<Order> orders =
                IntStream.rangeClosed(1, 100)
                        .mapToObj(i -> new Order(i, "DH-" + i, TTT_LAT, TTT_LON))
                        .toList();

        Result r = WarehouseSelector.select(orders, warehouses);

        assertThat(r.assigned())
                .extracting(a -> a.order().id())
                .containsExactlyElementsOf(LongStream.rangeClosed(1, 30).boxed().toList());
        assertThat(r.skipped()).hasSize(70);
        // Dùng hết chỗ từng kho, và liệt kê theo id tăng dần (thứ tự khóa dòng kho).
        assertThat(r.reservedByWarehouse())
                .containsExactly(Map.entry(1L, 5), Map.entry(2L, 10), Map.entry(3L, 15));
    }
}
