package com.example.autocrawlerdatasetgenerator.model;

public record PortalSessionResponse(
        boolean authenticated,
        String owner,
        String role,
        String tenantId,
        boolean globalAdmin,
        String sessionExpiresAt,
        String csrfToken
) {
}
