import java.util.*;
public class SelectorTest {
    static int fails = 0;
    static void check(String name, boolean ok, Object info) { System.out.println((ok ? "PASS " : "FAIL ") + name + " -> " + info); if (!ok) fails++; }
    static List<WarehouseSelector.Warehouse> wh(int... availOverride) {
        List<WarehouseSelector.Warehouse> l = new ArrayList<>(List.of(
            new WarehouseSelector.Warehouse(1L, "K-TTT", 21.027661501460578, 105.78492171249927, 300),
            new WarehouseSelector.Warehouse(2L, "K-SD", 21.046154996720368, 105.70200275897638, 390),
            new WarehouseSelector.Warehouse(3L, "K-YL", 21.023106432235874, 105.96294146676955, 500),
            new WarehouseSelector.Warehouse(4L, "K-TD", 20.98128284900327, 105.84550713675242, 250),
            new WarehouseSelector.Warehouse(5L, "K-LD", 20.971184735638236, 105.82831235657186, 270),
            new WarehouseSelector.Warehouse(6L, "K-KG", 20.98062832680405, 105.81780459434461, 330),
            new WarehouseSelector.Warehouse(7L, "K-ND", 21.048788959669587, 105.79544506176323, 240),
            new WarehouseSelector.Warehouse(8L, "K-HVT", 20.996219822727173, 105.82990221274233, 180),
            new WarehouseSelector.Warehouse(9L, "K-LT", 21.020123768288737, 105.8281049198806, 260),
            new WarehouseSelector.Warehouse(10L, "K-AC", 21.065802561955337, 105.82819945764042, 380),
            new WarehouseSelector.Warehouse(11L, "K-DN", 20.973489305204232, 105.74921957095043, 420),
            new WarehouseSelector.Warehouse(12L, "K-YX", 20.964689069809115, 105.7946162170381, 380),
            new WarehouseSelector.Warehouse(13L, "K-PNL", 21.024150312713907, 105.85905078795756, 210),
            new WarehouseSelector.Warehouse(14L, "K-ML2", 21.155274008283367, 105.76666379547012, 320),
            new WarehouseSelector.Warehouse(15L, "K-PK", 20.9869047111767, 105.79327224960747, 110),
            new WarehouseSelector.Warehouse(16L, "K-MD", 21.006967212035708, 105.78155270366291, 180),
            new WarehouseSelector.Warehouse(17L, "K-XL", 21.06436040973613, 105.81002883224086, 270),
            new WarehouseSelector.Warehouse(18L, "K-LH", 21.013300833374203, 105.81329616510386, 220),
            new WarehouseSelector.Warehouse(19L, "K-XP", 21.030689150865776, 105.73974958339308, 360),
            new WarehouseSelector.Warehouse(20L, "K-SS", 21.270158427648912, 105.85541352650213, 380)
        ));
        return l;
    }
    static WarehouseSelector.Warehouse with(WarehouseSelector.Warehouse w, int avail) { return new WarehouseSelector.Warehouse(w.id(), w.code(), w.lat(), w.lon(), avail); }
    public static void main(String[] a) {
        var W = wh();
        // TC-01: BNH đặt đúng tọa độ kho K-TTT
        var r = WarehouseSelector.select(List.of(new WarehouseSelector.Order(1,"DH-1",21.027661501460578,105.78492171249927)), W);
        check("TC-01 gần nhất = chính kho đó", r.assigned().get(0).warehouse().code().equals("K-TTT") && r.assigned().get(0).distanceKm() < 1e-9, r.assigned().get(0).warehouse().code());
        // TC-02: K-TTT đầy -> kho gần thứ 2
        var W2 = new ArrayList<>(W); W2.set(0, with(W.get(0), 0));
        r = WarehouseSelector.select(List.of(new WarehouseSelector.Order(1,"DH-1",21.027661501460578,105.78492171249927)), W2);
        var exp = W.stream().skip(1).min(Comparator.comparingDouble(w -> WarehouseSelector.distanceKm(21.027661501460578,105.78492171249927,w.lat(),w.lon()))).get().code();
        check("TC-02 kho gần nhất đầy -> kho gần thứ 2", r.assigned().get(0).warehouse().code().equals(exp), r.assigned().get(0).warehouse().code() + String.format(" (%.2f km)", r.assigned().get(0).distanceKm()));
        // TC-03: hòa khoảng cách -> mã kho nhỏ hơn
        var T = List.of(new WarehouseSelector.Warehouse(1,"K-B",21.0,105.9,5), new WarehouseSelector.Warehouse(2,"K-A",21.0,105.7,5));
        r = WarehouseSelector.select(List.of(new WarehouseSelector.Order(1,"DH-1",21.0,105.8)), T);
        check("TC-03 hòa -> mã nhỏ hơn (K-A)", r.assigned().get(0).warehouse().code().equals("K-A"), r.assigned().get(0).warehouse().code());
        // TC-04: kho chỉ còn 1 chỗ, 2 đơn cùng vị trí -> đơn 1 vào kho đó, đơn 2 sang kho khác
        var W4 = new ArrayList<>(W); int pk = 14; W4.set(pk, with(W.get(pk), 1));
        var p = W.get(pk);
        r = WarehouseSelector.select(List.of(new WarehouseSelector.Order(1,"DH-1",p.lat(),p.lon()), new WarehouseSelector.Order(2,"DH-2",p.lat(),p.lon())), W4);
        check("TC-04 trừ chỗ trong cùng lượt", r.assigned().get(0).warehouse().code().equals(p.code()) && !r.assigned().get(1).warehouse().code().equals(p.code()) && r.reservedByWarehouse().get(p.id()) == 1,
              r.assigned().get(0).warehouse().code() + ", " + r.assigned().get(1).warehouse().code());
        // TC-05: tất cả kho đầy -> skipped
        var W5 = W.stream().map(w -> with(w, 0)).toList();
        r = WarehouseSelector.select(List.of(new WarehouseSelector.Order(1,"DH-1",21.0,105.8)), W5);
        check("TC-05 hết kho -> đơn bị bỏ qua", r.assigned().isEmpty() && r.skipped().size() == 1, "skipped=" + r.skipped().size());
        // TC-06: 100 đơn, tổng chỗ trống 30 -> 30 assigned, 70 skipped, không kho nào âm
        var W6 = W.stream().map(w -> with(w, w.id() <= 3 ? 10 : 0)).toList();
        List<WarehouseSelector.Order> os = new ArrayList<>();
        Random rnd = new Random(1);
        for (int i = 0; i < 100; i++) os.add(new WarehouseSelector.Order(i, "DH-" + i, 20.95 + rnd.nextDouble() * 0.3, 105.7 + rnd.nextDouble() * 0.3));
        r = WarehouseSelector.select(os, W6);
        check("TC-06 100 đơn / 30 chỗ", r.assigned().size() == 30 && r.skipped().size() == 70 && r.reservedByWarehouse().values().stream().allMatch(n -> n == 10), r.reservedByWarehouse());
        // TC-07: khoảng cách K-TTT -> K-SS (sanity)
        check("TC-07 Haversine K-TTT→K-SS ≈ 27 km", Math.abs(WarehouseSelector.distanceKm(W.get(0).lat(),W.get(0).lon(),W.get(19).lat(),W.get(19).lon()) - 27) < 2,
              String.format("%.2f km", WarehouseSelector.distanceKm(W.get(0).lat(),W.get(0).lon(),W.get(19).lat(),W.get(19).lon())));
        // Hiệu năng: 100 đơn × 20 kho
        long t0 = System.nanoTime(); for (int k = 0; k < 1000; k++) WarehouseSelector.select(os, W); long t1 = System.nanoTime();
        System.out.printf("PERF 1 lượt 100 đơn × 20 kho ≈ %.3f ms%n", (t1 - t0) / 1e6 / 1000);
        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAIL");
    }
}
