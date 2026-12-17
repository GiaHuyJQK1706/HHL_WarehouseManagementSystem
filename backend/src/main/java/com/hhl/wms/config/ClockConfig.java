package com.hhl.wms.config;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Múi giờ nghiệp vụ Asia/Ho_Chi_Minh (AD-09). Service lấy thời gian qua {@link Clock} để test dùng
 * {@code Clock.fixed(...)}.
 */
@Configuration
public class ClockConfig {

    public static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Bean
    Clock clock() {
        return Clock.system(ZONE);
    }
}
