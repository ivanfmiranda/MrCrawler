package com.autocrawler.catalogconsumer.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Configuration
public class AppConfig {
    @Bean(destroyMethod = "shutdown")
    public ExecutorService importExecutor(CatalogImportProperties properties) {
        return Executors.newFixedThreadPool(Math.max(1, properties.getAsyncThreadPoolSize()));
    }

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
