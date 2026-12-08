package com.xianting.manage.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * 评测执行专用线程池：一个批次内逐题串行调用模型，core 1 即可；
 * max 2 + queue 10 允许少量批次排队，超出由调用线程拒绝策略兜底。
 */
@Configuration
public class AsyncConfig {

    @Bean("evaluationExecutor")
    public ThreadPoolTaskExecutor evaluationExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(10);
        executor.setThreadNamePrefix("evaluation-");
        return executor;
    }
}
