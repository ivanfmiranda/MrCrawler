package com.example.autocrawlerdatasetgenerator.controller;

import com.example.autocrawlerdatasetgenerator.model.DatasetCatalogCard;
import com.example.autocrawlerdatasetgenerator.service.DatasetCatalogService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DatasetCatalogControllerTest {

    @Test
    void listCatalogShouldReturnOkWhenEnabled() {
        DatasetCatalogService service = mock(DatasetCatalogService.class);
        when(service.isEnabled()).thenReturn(true);
        when(service.listPublicCards(20)).thenReturn(List.of(
                new DatasetCatalogCard(
                        "phones",
                        "Phones dataset",
                        "example.com",
                        "Example",
                        "internal",
                        null,
                        "public",
                        "daily",
                        "updated 1h ago",
                        3,
                        3,
                        0.91,
                        100,
                        500,
                        "2026-02-24T00:00:00Z"
                )
        ));

        DatasetCatalogController controller = new DatasetCatalogController(service);
        ResponseEntity<?> response = controller.listCatalogDatasets(20);
        assertEquals(HttpStatus.OK, response.getStatusCode());
    }

    @Test
    void detailShouldReturnNotFoundWhenMissing() {
        DatasetCatalogService service = mock(DatasetCatalogService.class);
        when(service.isEnabled()).thenReturn(true);
        when(service.detail("missing", 10)).thenReturn(Optional.empty());

        DatasetCatalogController controller = new DatasetCatalogController(service);
        ResponseEntity<?> response = controller.catalogDatasetDetail("missing", 10);
        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    }
}
