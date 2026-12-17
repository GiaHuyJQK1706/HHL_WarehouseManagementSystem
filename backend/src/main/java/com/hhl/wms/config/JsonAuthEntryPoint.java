package com.hhl.wms.config;

import com.hhl.wms.common.ApiResponse;
import com.hhl.wms.common.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Thiếu / sai / hết hạn token → HTTP 401 + JSON chuẩn SYSS-0002 (thiết kế 2.6.2). */
@Component
public class JsonAuthEntryPoint implements AuthenticationEntryPoint {

    static final String MESSAGE = "Chưa đăng nhập hoặc phiên đăng nhập đã hết hạn";

    private final JsonMapper jsonMapper;

    public JsonAuthEntryPoint(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    @Override
    public void commence(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException authException)
            throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        jsonMapper.writeValue(
                response.getOutputStream(), ApiResponse.error(ErrorCode.SYSS_0002, MESSAGE));
    }
}
