package com.example.autocrawlerdatasetgenerator.model;

public record PortalMagicLinkResponse(
        boolean accepted,
        String email,
        String expiresAt,
        String delivery,
        String previewLink
) {
}
