package com.autocrawler.catalogconsumer;

import com.autocrawler.catalogconsumer.config.CatalogImportProperties;
import com.autocrawler.catalogconsumer.config.CatalogLlmProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties({CatalogImportProperties.class, CatalogLlmProperties.class})
public class CatalogConsumerApplication {
    public static void main(String[] args) {
        SpringApplication.run(CatalogConsumerApplication.class, args);
    }
}
