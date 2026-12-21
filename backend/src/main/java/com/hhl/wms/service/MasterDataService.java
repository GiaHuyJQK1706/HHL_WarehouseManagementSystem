package com.hhl.wms.service;

import com.hhl.wms.dto.master.FailReasonDto;
import com.hhl.wms.dto.master.WarehouseDto;
import com.hhl.wms.repository.WarehouseRepository;
import java.util.List;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Master data cho combobox: 20 kho (API-02) và 5 lý do giao thất bại (API-03). */
@Service
public class MasterDataService {

    private final WarehouseRepository warehouses;
    private final JdbcTemplate jdbc;

    public MasterDataService(WarehouseRepository warehouses, JdbcTemplate jdbc) {
        this.warehouses = warehouses;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<WarehouseDto> warehouses() {
        return warehouses.findAll(Sort.by("code")).stream()
                .map(w ->
                        new WarehouseDto(
                                w.getCode(),
                                w.getName(),
                                w.getAddress(),
                                w.getLatitude(),
                                w.getLongitude(),
                                w.getCapacity(),
                                w.getAvailable()))
                .toList();
    }

    /** Bảng 5 dòng cố định, đọc thẳng bằng SQL nên không cần entity. */
    @Transactional(readOnly = true)
    public List<FailReasonDto> failReasons() {
        return jdbc.query(
                "SELECT code, description FROM fail_reason ORDER BY sort_order",
                (rs, i) -> new FailReasonDto(rs.getString("code"), rs.getString("description")));
    }
}
