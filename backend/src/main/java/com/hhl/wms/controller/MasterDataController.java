package com.hhl.wms.controller;

import com.hhl.wms.common.ApiResponse;
import com.hhl.wms.dto.master.FailReasonDto;
import com.hhl.wms.dto.master.WarehouseDto;
import com.hhl.wms.service.MasterDataService;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** API-02, API-03: dữ liệu cho combobox (kho, lý do giao thất bại). */
@RestController
@RequestMapping("/api")
public class MasterDataController {

    private final MasterDataService masterData;

    public MasterDataController(MasterDataService masterData) {
        this.masterData = masterData;
    }

    @GetMapping("/warehouses")
    public ApiResponse<List<WarehouseDto>> warehouses() {
        return ApiResponse.ok(masterData.warehouses());
    }

    @GetMapping("/fail-reasons")
    public ApiResponse<List<FailReasonDto>> failReasons() {
        return ApiResponse.ok(masterData.failReasons());
    }
}
