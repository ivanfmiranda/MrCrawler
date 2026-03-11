package com.example.autocrawlerdatasetgenerator.core;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class VisitedUrlStore {
    private final Set<String> visitedUrls = ConcurrentHashMap.newKeySet();
    private final Path persistencePath;

    public VisitedUrlStore() {
        this(null);
    }

    public VisitedUrlStore(Path persistencePath) {
        this.persistencePath = persistencePath;
        loadFromDisk();
    }

    public synchronized boolean markVisited(String canonicalUrl) {
        if (canonicalUrl == null || canonicalUrl.isBlank()) {
            return false;
        }
        if (!visitedUrls.add(canonicalUrl)) {
            return false;
        }
        append(canonicalUrl);
        return true;
    }

    public int size() {
        return visitedUrls.size();
    }

    private void loadFromDisk() {
        if (persistencePath == null) {
            return;
        }
        try {
            if (!Files.exists(persistencePath)) {
                return;
            }
            List<String> lines = Files.readAllLines(persistencePath, StandardCharsets.UTF_8);
            for (String line : lines) {
                if (line != null && !line.isBlank()) {
                    visitedUrls.add(line.trim());
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void append(String value) {
        if (persistencePath == null) {
            return;
        }
        try {
            Path parent = persistencePath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(
                    persistencePath,
                    value + System.lineSeparator(),
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE,
                    StandardOpenOption.APPEND
            );
        } catch (Exception ignored) {
        }
    }
}
