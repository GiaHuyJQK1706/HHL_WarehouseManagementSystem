package com.hhl.wms.controller;

import com.hhl.wms.common.ApiResponse;
import com.hhl.wms.dto.auth.LoginRequest;
import com.hhl.wms.dto.auth.LoginResponse;
import com.hhl.wms.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** API-01. Endpoint duy nhất không cần token (cùng với health). */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public ApiResponse<LoginResponse> login(
            @Valid @RequestBody LoginRequest req, HttpServletRequest http) {
        // IP chỉ dùng cho log LOGIN_FAIL. Sau Nginx cần bật forward-headers-strategy để có IP thật.
        return ApiResponse.ok(authService.login(req, http.getRemoteAddr()));
    }
}
