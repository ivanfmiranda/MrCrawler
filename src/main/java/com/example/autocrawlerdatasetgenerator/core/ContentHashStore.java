package com.example.autocrawlerdatasetgenerator.core;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class ContentHashStore {
    private final Set<String> seenHashes = ConcurrentHashMap.newKeySet();
    private final Path persistencePath;

    public ContentHashStore() {
        this(null);
    }

    public ContentHashStore(Path persistencePath) {
        this.persistencePath = persistencePath;
        loadFromDisk();
    }

    public synchronized boolean markIfNew(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        return markHashIfNew(sha256(normalize(text)));
    }

    public synchronized boolean markHashIfNew(String hash) {
        if (hash == null || hash.isBlank()) {
            return false;
        }
        String normalizedHash = hash.trim().toLowerCase(Locale.ROOT);
        if (!seenHashes.add(normalizedHash)) {
            return false;
        }
        append(normalizedHash);
        return true;
    }

    private static String normalize(String text) {
        return text.replaceAll("\\s+", " ")
                .trim()
                .toLowerCase(Locale.ROOT);
    }

    private static String sha256(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return value;
        }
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
                    seenHashes.add(line.trim());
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
