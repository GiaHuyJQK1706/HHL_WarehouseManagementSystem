package com.hhl.wms.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.hhl.wms.config.ClockConfig;
import com.hhl.wms.config.DispatchProperties;
import com.hhl.wms.service.DispatchService;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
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

/** Lịch BATCH-01 và công tắc bật/tắt, đọc từ chính {@code application.yml}. Không cần DB. */
class DispatchJobTest {

    @Configuration
    @Import(DispatchJob.class)
    @EnableConfigurationProperties(DispatchProperties.class)
    static class Config {
        @Bean
        DispatchService dispatchService() {
            return mock(DispatchService.class);
        }
    }

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withInitializer(new ConfigDataApplicationContextInitializer())
                    .withUserConfiguration(Config.class);

    @Test
    void enabledByDefaultAndRunsAsSystem() {
        runner.run(ctx -> {
            ctx.getBean(DispatchJob.class).run();
            verify(ctx.getBean(DispatchService.class)).run(TriggerType.SCHEDULE, "system");
        });
    }

    @Test
    void disabledByProperty() {
        runner.withPropertyValues("wms.batch.dispatch.enabled=false")
                .run(ctx -> assertThat(ctx).doesNotHaveBean(DispatchJob.class));
    }

    @Test
    void cronFiresAtMinutes00_20_40() {
        runner.run(ctx -> {
            Environment env = ctx.getEnvironment();
            CronExpression cron =
                    CronExpression.parse(env.getRequiredProperty("wms.batch.dispatch.cron"));
            ZonedDateTime from = LocalDateTime.of(2026, 11, 30, 22, 59).atZone(ClockConfig.ZONE);

            assertThat(Stream.iterate(cron.next(from), cron::next).limit(4))
                    .extracting(t -> t.toLocalDateTime().toString())
                    .containsExactly(
                            "2026-11-30T23:00",
                            "2026-11-30T23:20",
                            "2026-11-30T23:40",
                            "2026-12-01T00:00");
            assertThat(env.getProperty("wms.batch.dispatch.zone")).isEqualTo("Asia/Ho_Chi_Minh");
        });
    }

    /** BR-01 giới hạn 100 đơn/lượt; lock_timeout = 0 nghĩa là chờ vô hạn nên không cho phép. */
    @Test
    void invalidConfigStopsStartup() {
        runner.withPropertyValues("wms.batch.dispatch.batch-size=101")
                .run(ctx -> assertThat(ctx).hasFailed());
        runner.withPropertyValues("wms.batch.dispatch.lock-timeout=0s")
                .run(ctx -> assertThat(ctx).hasFailed());
    }
}
