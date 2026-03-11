package com.autocrawler.catalogconsumer.integration;

import com.autocrawler.catalogconsumer.domain.enums.DatasetMode;
import com.autocrawler.catalogconsumer.domain.enums.ImportRunStatus;
import com.autocrawler.catalogconsumer.dto.ImportRequestDto;
import com.autocrawler.catalogconsumer.dto.ImportRunDto;
import com.autocrawler.catalogconsumer.service.CatalogQueryService;
import com.autocrawler.catalogconsumer.service.ImportOrchestratorService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@EnabledIfEnvironmentVariable(named = "RUN_CATALOG_INTEGRATION", matches = "true")
class ImportDatasetIntegrationTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("catalog_consumer_test")
            .withUsername("catalog")
            .withPassword("catalog");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("CATALOG_DB_URL", POSTGRES::getJdbcUrl);
        registry.add("CATALOG_DB_USER", POSTGRES::getUsername);
        registry.add("CATALOG_DB_PASSWORD", POSTGRES::getPassword);
        registry.add("catalog.import.exports-dir", () -> "target/test-exports");
    }

    @Autowired
    private ImportOrchestratorService importOrchestratorService;

    @Autowired
    private CatalogQueryService catalogQueryService;

    @Test
    void shouldImportSampleAndProduceCanonicalParts() throws Exception {
        Path tempInput = Files.createTempFile("catalog-sample-", ".jsonl");
        try (InputStream input = getClass().getClassLoader().getResourceAsStream("sample/small-autoparts-sample.jsonl")) {
            Assertions.assertNotNull(input);
            Files.copy(input, tempInput, StandardCopyOption.REPLACE_EXISTING);
        }

        ImportRequestDto request = new ImportRequestDto();
        request.setInputPath(tempInput.toAbsolutePath().toString());
        request.setDatasetName("small-autoparts-catalog");
        request.setDatasetVersion(9001);
        request.setMode(DatasetMode.DISCOVER);
        request.setTarget("marketplace-ml");
        request.setPersistRawRecords(true);
        request.setSampleLimit(0);

        ImportRunDto run = importOrchestratorService.runSynchronously(request);
        Assertions.assertEquals(ImportRunStatus.COMPLETED, run.status());
        Assertions.assertTrue(run.recordsParsed() > 0);
        Assertions.assertTrue(run.rowsOutAll() > 0);
        Assertions.assertTrue(run.canonicalParts() > 0);

        var metrics = catalogQueryService.latestMetrics();
        Assertions.assertTrue(metrics.totalParts() >= run.rowsOutAll());
        Assertions.assertTrue(metrics.productReadyRate() >= 0.0);
        Assertions.assertFalse(catalogQueryService.searchParts("bosch", 10).isEmpty());
    }
}
