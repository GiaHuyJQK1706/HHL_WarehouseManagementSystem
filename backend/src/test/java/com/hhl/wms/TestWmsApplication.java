package com.hhl.wms;

import org.springframework.boot.SpringApplication;

/**
 * Chạy BE với Postgres tạm bằng Testcontainers (không cần docker compose): ./mvnw
 * spring-boot:test-run
 */
public class TestWmsApplication {

    public static void main(String[] args) {
        SpringApplication.from(WmsApplication::main)
                .with(TestcontainersConfiguration.class)
                .run(args);
    }
}
