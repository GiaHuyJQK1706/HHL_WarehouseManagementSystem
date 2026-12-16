package com.hhl.wms.config;

import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Dừng BE ngay khi khởi động nếu cấu hình prod sai (thiết kế 2.1.6, AD-10): APP_PUBLIC_URL,
 * JWT_SECRET, MAIL_HOST.
 */
@Component
@Profile("prod")
public class ProdConfigValidator implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(ProdConfigValidator.class);

    private final AppProperties app;
    private final String mailHost;

    public ProdConfigValidator(AppProperties app, @Value("${spring.mail.host:}") String mailHost) {
        this.app = app;
        this.mailHost = mailHost;
    }

    @Override
    public void afterPropertiesSet() {
        List<String> errors = validate(app, mailHost);
        if (!errors.isEmpty()) {
            throw new IllegalStateException(
                    "Cấu hình prod không hợp lệ: " + String.join("; ", errors));
        }
        log.info("Cấu hình prod hợp lệ");
    }

    static List<String> validate(AppProperties app, String mailHost) {
        List<String> errors = new ArrayList<>();
        String url = app.publicUrl();
        if (url == null
                || url.isBlank()
                || !url.startsWith("https://")
                || url.contains("localhost")
                || url.contains("127.0.0.1")
                || url.endsWith("/")) {
            errors.add(
                    "APP_PUBLIC_URL phải bắt đầu bằng https://, không chứa localhost/127.0.0.1,"
                            + " không có / ở cuối");
        }
        if (app.jwt() == null
                || app.jwt().secret() == null
                || app.jwt().secretBytes().length < AppProperties.MIN_JWT_SECRET_BYTES) {
            errors.add("JWT_SECRET phải dài tối thiểu 32 byte");
        }
        if (mailHost == null || mailHost.isBlank() || "localhost".equalsIgnoreCase(mailHost)) {
            errors.add("MAIL_HOST không được trống hoặc là localhost");
        }
        return errors;
    }
}
