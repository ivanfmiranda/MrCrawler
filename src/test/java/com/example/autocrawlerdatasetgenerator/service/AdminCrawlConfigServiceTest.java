package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.model.AdminCrawlConfigPreset;
import com.example.autocrawlerdatasetgenerator.model.AdminCrawlForm;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdminCrawlConfigServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void shouldSaveAndLoadConfigUsingFileFallback() {
        Path store = tempDir.resolve("admin-crawl-configs.json");
        AdminCrawlConfigService service = new AdminCrawlConfigService(
                false,
                "",
                "",
                "",
                true,
                true,
                true,
                true,
                store.toString()
        );

        AdminCrawlForm form = new AdminCrawlForm();
        form.setDatasetName("auto-parts");
        form.setTerms("autopecas");
        form.setSeeds("https://example.com/produto");

        AdminCrawlConfigService.SaveResult saved = service.saveConfig("default-discover", form);
        assertTrue(saved.saved());
        assertFalse(saved.configId().isBlank());

        List<AdminCrawlConfigPreset> list = service.listConfigs();
        assertEquals(1, list.size());
        assertEquals("default-discover", list.get(0).configName());

        Optional<AdminCrawlConfigPreset> loadedOpt = service.loadConfig(saved.configId());
        assertTrue(loadedOpt.isPresent());
        assertEquals("auto-parts", loadedOpt.get().form().getDatasetName());
        assertEquals("autopecas", loadedOpt.get().form().getTerms());
    }
}
