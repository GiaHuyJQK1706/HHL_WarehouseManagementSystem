package com.hhl.wms.service;

import com.hhl.wms.entity.Warehouse;
import com.hhl.wms.repository.WarehouseRepository;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Bảng tra mã kho → id của 20 kho (master data, không đổi khi chạy), nạp 1 lần ở lần dùng đầu.
 *
 * <p>Chỉ cache mã/id. Số chỗ trống {@code available} thay đổi liên tục nên API-02 vẫn đọc DB.
 */
@Component
public class WarehouseCodeCache {

    private final WarehouseRepository warehouses;

    /**
     * volatile + gán 1 lần map bất biến: nhiều thread cùng nạp lần đầu cũng chỉ ra cùng nội dung.
     */
    private volatile Map<String, Long> idByCode;

    public WarehouseCodeCache(WarehouseRepository warehouses) {
        this.warehouses = warehouses;
    }

    public Optional<Long> idOf(String code) {
        return Optional.ofNullable(codes().get(code));
    }

    private Map<String, Long> codes() {
        Map<String, Long> map = idByCode;
        if (map == null) {
            map =
                    warehouses.findAll().stream()
                            .collect(
                                    Collectors.toUnmodifiableMap(
                                            Warehouse::getCode, Warehouse::getId, (a, b) -> a));
            idByCode = map;
        }
        return map;
    }
}
