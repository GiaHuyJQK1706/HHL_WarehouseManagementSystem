package com.hhl.wms.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** Ghi 1 dòng INFO public-url mỗi lần khởi động để đối chiếu link QR (thiết kế 2.1.6). */
@Component
public class StartupInfoLogger {

    private static final Logger log = LoggerFactory.getLogger(StartupInfoLogger.class);

    private final AppProperties app;
    private final Environment env;

    public StartupInfoLogger(AppProperties app, Environment env) {
        this.app = app;
        this.env = env;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void logInfo() {
        log.info(
                "WMS started: profiles={} public-url={}",
                String.join(",", env.getActiveProfiles()),
                app.publicUrl());
    }
}
