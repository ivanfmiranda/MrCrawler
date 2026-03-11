package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.model.CrawlRequest;
import com.example.autocrawlerdatasetgenerator.model.CrawlRunContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.BufferedWriter;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.zip.GZIPOutputStream;

@Service
public class RawPageStorageService {
    private final boolean enabledByDefault;
    private final String defaultBaseDir;
    private final boolean compressByDefault;

    public RawPageStorageService(
            @Value("${crawler.raw-storage.enabled:true}") boolean enabledByDefault,
            @Value("${crawler.raw-storage.dir:raw-pages}") String defaultBaseDir,
            @Value("${crawler.raw-storage.compress:true}") boolean compressByDefault
    ) {
        this.enabledByDefault = enabledByDefault;
        this.defaultBaseDir = defaultBaseDir;
        this.compressByDefault = compressByDefault;
    }

    public String store(
            CrawlRequest request,
            CrawlRunContext runContext,
            String url,
            String contentType,
            String body
    ) {
        if (!isEnabled(request)) {
            return "";
        }
        if (runContext == null || body == null || body.isBlank()) {
            return "";
        }
        try {
            String baseDir = resolveBaseDir(request);
            boolean compress = resolveCompression(request);

            String dataset = sanitizeSegment(runContext.datasetName());
            String version = String.format("v%04d", Math.max(1, runContext.datasetVersion()));
            String extension = extensionForContentType(contentType);
            String fileHash = sha256(url == null ? "" : url);
            String fileName = fileHash + "." + extension + (compress ? ".gz" : "");

            Path filePath = Paths.get(baseDir, dataset, version, fileName);
            Path parent = filePath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }

            if (compress) {
                try (GZIPOutputStream gzip = new GZIPOutputStream(Files.newOutputStream(filePath));
                     BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(gzip, StandardCharsets.UTF_8))) {
                    writer.write(body);
                }
            } else {
                Files.writeString(filePath, body, StandardCharsets.UTF_8);
            }

            return filePath.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private boolean isEnabled(CrawlRequest request) {
        if (!enabledByDefault) {
            return false;
        }
        return request == null || request.isStoreRawPages();
    }

    private String resolveBaseDir(CrawlRequest request) {
        if (request != null && request.getRawStorageDir() != null && !request.getRawStorageDir().isBlank()) {
            return request.getRawStorageDir().trim();
        }
        return defaultBaseDir;
    }

    private boolean resolveCompression(CrawlRequest request) {
        if (request != null && request.getRawStorageCompress() != null) {
            return request.getRawStorageCompress();
        }
        return compressByDefault;
    }

    private static String extensionForContentType(String contentType) {
        String ct = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        if (ct.contains("markdown") || ct.contains("text/x-markdown")) {
            return "md";
        }
        if (ct.contains("text/plain")) {
            return "txt";
        }
        if (ct.contains("json")) {
            return "json";
        }
        return "html";
    }

    private static String sanitizeSegment(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        normalized = normalized.replaceAll("[^a-z0-9\\-_]+", "-")
                .replaceAll("-{2,}", "-")
                .replaceAll("^-+", "")
                .replaceAll("-+$", "");
        return normalized.isBlank() ? "dataset" : normalized;
    }

    private static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(input.hashCode());
        }
    }
}
