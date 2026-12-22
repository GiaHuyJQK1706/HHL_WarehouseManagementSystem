package com.hhl.wms.config;

import com.hhl.wms.security.CurrentUser;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Ghi 1 dòng INFO cho mỗi request {@code /api/**}: username, API, HTTP status, thời gian xử lý
 * (thiết kế 2.7.0). Không ghi query string và body vì có SĐT khách hàng, mật khẩu.
 *
 * <p>Đặt ngay sau {@code SecurityContextHolderFilter} trong chuỗi filter: bao được cả request bị
 * trả 401, và lúc ghi log thì context vẫn còn để đọc username. Không khai báo {@code @Component} vì
 * Spring Boot sẽ đăng ký thêm 1 lần nữa ngoài chuỗi Security.
 */
class RequestLogFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RequestLogFilter.class);

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/"); // bỏ qua health check gọi liên tục
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long start = System.nanoTime();
        try {
            chain.doFilter(request, response);
        } finally {
            long millis = (System.nanoTime() - start) / 1_000_000;
            log.info(
                    "API user={} {} {} status={} {}ms",
                    username(),
                    request.getMethod(),
                    request.getRequestURI(),
                    response.getStatus(),
                    millis);
        }
    }

    private static String username() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof CurrentUser user
                ? user.username()
                : "-";
    }
}
