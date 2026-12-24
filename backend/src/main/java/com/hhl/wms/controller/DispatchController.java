package com.hhl.wms.controller;

import com.hhl.wms.batch.TriggerType;
import com.hhl.wms.common.ApiResponse;
import com.hhl.wms.common.BusinessException;
import com.hhl.wms.common.ErrorCode;
import com.hhl.wms.dto.dispatch.DispatchResult;
import com.hhl.wms.security.CurrentUser;
import com.hhl.wms.service.DispatchService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** API-10: chạy điều phối thủ công, dùng chung {@link DispatchService} và khóa với BATCH-01. */
@RestController
@RequestMapping("/api/dispatch")
public class DispatchController {

    static final String ALREADY_RUNNING = "Đang có lượt điều phối khác chạy, vui lòng thử lại sau.";

    private final DispatchService dispatchService;

    public DispatchController(DispatchService dispatchService) {
        this.dispatchService = dispatchService;
    }

    /** Chạy xong mới trả kết quả. Lượt khác đang chạy → 409 SYSS-0002. */
    @PostMapping("/run")
    public ApiResponse<DispatchResult> run(@AuthenticationPrincipal CurrentUser user) {
        return dispatchService
                .run(TriggerType.MANUAL, user.username())
                .map(ApiResponse::ok)
                .orElseThrow(() ->
                        new BusinessException(
                                ErrorCode.SYSS_0002, HttpStatus.CONFLICT, ALREADY_RUNNING));
    }
}
