package com.hhl.wms.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.hhl.wms.config.ClockConfig;
import com.hhl.wms.config.ReturnProperties;
import com.hhl.wms.service.ReturnService;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.support.CronExpression;

/** Lịch BATCH-02 và công tắc bật/tắt, đọc từ chính {@code application.yml}. Không cần DB. */
class ReturnJobTest {

    @Configuration
    @Import(ReturnJob.class)
    @EnableConfigurationProperties(ReturnProperties.class)
    static class Config {
        @Bean
        ReturnService returnService() {
            return mock(ReturnService.class);
        }
    }

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withInitializer(new ConfigDataApplicationContextInitializer())
                    .withUserConfiguration(Config.class);

    @Test
    void enabledByDefaultAndRunsAsSystem() {
        runner.run(ctx -> {
            ctx.getBean(ReturnJob.class).run();
            verify(ctx.getBean(ReturnService.class)).run(TriggerType.SCHEDULE, "system");
        });
    }

    @Test
    void disabledByProperty() {
        runner.withPropertyValues("wms.batch.return.enabled=false")
                .run(ctx -> assertThat(ctx).doesNotHaveBean(ReturnJob.class));
    }

    /** RT-08, Q-08: 13 lượt mỗi ngày, gồm cả 22:00; sau 22:00 là 10:00 hôm sau. */
    @Test
    void cronFiresHourlyFrom10To22() {
        runner.run(ctx -> {
            Environment env = ctx.getEnvironment();
            CronExpression cron =
                    CronExpression.parse(env.getRequiredProperty("wms.batch.return.cron"));
            ZonedDateTime from = LocalDateTime.of(2026, 11, 30, 0, 0).atZone(ClockConfig.ZONE);

            assertThat(Stream.iterate(cron.next(from), cron::next).limit(14))
                    .extracting(ZonedDateTime::toLocalDateTime)
                    .containsExactlyElementsOf(
                            IntStream.rangeClosed(0, 13)
                                    .mapToObj(i ->
                                            i < 13
                                                    ? LocalDateTime.of(2026, 11, 30, 10 + i, 0)
                                                    : LocalDateTime.of(2026, 12, 1, 10, 0))
                                    .toList());
            assertThat(env.getProperty("wms.batch.return.zone")).isEqualTo("Asia/Ho_Chi_Minh");
        });
    }

    /** NFR-03 giới hạn 100 đơn/lượt; FR-09 hoàn từ 3 lần; lock_timeout = 0 là chờ vô hạn. */
    @Test
    void invalidConfigStopsStartup() {
        runner.withPropertyValues("wms.batch.return.batch-size=101")
                .run(ctx -> assertThat(ctx).hasFailed());
        runner.withPropertyValues("wms.batch.return.min-fail-count=2")
                .run(ctx -> assertThat(ctx).hasFailed());
        runner.withPropertyValues("wms.batch.return.lock-timeout=0s")
                .run(ctx -> assertThat(ctx).hasFailed());
    }
}
