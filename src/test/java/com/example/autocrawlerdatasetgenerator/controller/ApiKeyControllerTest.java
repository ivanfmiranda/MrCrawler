package com.example.autocrawlerdatasetgenerator.controller;

import com.example.autocrawlerdatasetgenerator.model.ApiKeyCreateRequest;
import com.example.autocrawlerdatasetgenerator.model.ApiKeyIssueResult;
import com.example.autocrawlerdatasetgenerator.service.ApiAccessService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ApiKeyControllerTest {

    @Test
    void createApiKeyShouldReturnCreatedWhenAdminTokenIsValid() {
        ApiAccessService accessService = mock(ApiAccessService.class);
        when(accessService.isEnabled()).thenReturn(true);
        when(accessService.hasAdminTokenConfigured()).thenReturn(true);
        when(accessService.isAdminTokenValid("secret")).thenReturn(true);
        when(accessService.createKey(org.mockito.ArgumentMatchers.any(ApiKeyCreateRequest.class)))
                .thenReturn(new ApiKeyIssueResult(
                        "key-id",
                        "ak_prefix",
                        "ak_secret",
                        "main",
                        "owner",
                        "customer-1",
                        "pro",
                        true,
                        100,
                        80,
                        20,
                        1000000L,
                        4,
                        60,
                        120,
                        200,
                        true,
                        "2026-02-23T00:00:00Z",
                        null
                ));

        ApiKeyController controller = new ApiKeyController(accessService);
        ApiKeyCreateRequest request = new ApiKeyCreateRequest();
        request.setOwner("owner");
        request.setPlan("pro");

        ResponseEntity<?> response = controller.createApiKey("secret", request);
        assertEquals(HttpStatus.CREATED, response.getStatusCode());
    }

    @Test
    void createApiKeyShouldReturnUnauthorizedWhenAdminTokenIsInvalid() {
        ApiAccessService accessService = mock(ApiAccessService.class);
        when(accessService.isEnabled()).thenReturn(true);
        when(accessService.hasAdminTokenConfigured()).thenReturn(true);
        when(accessService.isAdminTokenValid("bad")).thenReturn(false);

        ApiKeyController controller = new ApiKeyController(accessService);
        ApiKeyCreateRequest request = new ApiKeyCreateRequest();
        request.setOwner("owner");

        ResponseEntity<?> response = controller.createApiKey("bad", request);
        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
    }

    @Test
    void rotateShouldReturnNotFoundWhenKeyDoesNotExist() {
        ApiAccessService accessService = mock(ApiAccessService.class);
        when(accessService.isEnabled()).thenReturn(true);
        when(accessService.hasAdminTokenConfigured()).thenReturn(true);
        when(accessService.isAdminTokenValid("secret")).thenReturn(true);
        when(accessService.rotateKey("missing")).thenReturn(Optional.empty());

        ApiKeyController controller = new ApiKeyController(accessService);
        ResponseEntity<?> response = controller.rotateApiKey("secret", "missing");
        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    }
}
