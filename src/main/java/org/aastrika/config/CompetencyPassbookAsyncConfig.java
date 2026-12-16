package org.aastrika.config;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Executor for the competency passbook update that runs after assessment submit (one hierarchy call
 * plus one passbook write per level), so the submit response does not wait for it.
 *
 * <p>{@code CallerRunsPolicy}: if the queue fills, the submitting thread runs the update instead of it
 * being dropped. {@code setWaitForTasksToCompleteOnShutdown} lets a rolling deploy drain queued updates.
 * {@code @EnableAsync} is already declared on {@link BulkUploadAsyncConfig}.
 */
@Configuration
public class CompetencyPassbookAsyncConfig {

    public static final String EXECUTOR = "competencyPassbookExecutor";

    @Bean(EXECUTOR)
    public Executor competencyPassbookExecutor(
            @Value("${competency-passbook.worker.core-pool-size:2}") int corePoolSize,
            @Value("${competency-passbook.worker.max-pool-size:4}") int maxPoolSize,
            @Value("${competency-passbook.worker.queue-capacity:500}") int queueCapacity,
            @Value("${competency-passbook.worker.shutdown-await-seconds:30}") int awaitSeconds) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(corePoolSize);
        executor.setMaxPoolSize(maxPoolSize);
        executor.setQueueCapacity(queueCapacity);
        executor.setThreadNamePrefix("competency-passbook-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(awaitSeconds);
        executor.initialize();
        return executor;
    }
}
