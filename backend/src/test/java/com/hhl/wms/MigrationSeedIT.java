package com.hhl.wms;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** Smoke IT bước 4.3: Flyway V1-V3 chạy được và seed đúng 20 / 5950 / 5 / 4 / 30. */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class MigrationSeedIT {

    @Autowired JdbcTemplate jdbc;

    @Test
    void seedMasterDataMatchesDesign() {
        Map<String, Object> row =
                jdbc.queryForMap(
                        """
                        SELECT (SELECT count(*) FROM warehouse)          AS warehouses,
                               (SELECT sum(capacity) FROM warehouse)     AS capacity,
                               (SELECT count(*) FROM fail_reason)        AS reasons,
                               (SELECT count(*) FROM users)              AS users,
                               (SELECT count(*) FROM user_warehouse)     AS user_wh
                        """);

        assertThat(((Number) row.get("warehouses")).longValue()).isEqualTo(20);
        assertThat(((Number) row.get("capacity")).longValue()).isEqualTo(5950);
        assertThat(((Number) row.get("reasons")).longValue()).isEqualTo(5);
        assertThat(((Number) row.get("users")).longValue()).isEqualTo(4);
        assertThat(((Number) row.get("user_wh")).longValue()).isEqualTo(30);
    }
}
