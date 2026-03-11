package com.example.autocrawlerdatasetgenerator.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

@Service
public class AdminTermBankService {
    private final Path filePath;
    private final Object lock = new Object();

    public AdminTermBankService(
            @Value("${admin.terms-bank.file:${ADMIN_TERMS_BANK_FILE:data/admin-terms-bank.txt}}") String rawPath
    ) {
        Path normalized = rawPath == null || rawPath.isBlank()
                ? Path.of("data/admin-terms-bank.txt")
                : Path.of(rawPath.trim());
        this.filePath = normalized.toAbsolutePath().normalize();
    }

    public void recordTerms(Collection<String> terms) {
        Set<String> normalized = normalizeTerms(terms);
        if (normalized.isEmpty()) {
            return;
        }
        synchronized (lock) {
            TreeSet<String> merged = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            merged.addAll(readUnsafe());
            merged.addAll(normalized);
            writeUnsafe(new ArrayList<>(merged));
        }
    }

    public List<String> listTerms(int limit) {
        int safeLimit = Math.max(1, Math.min(5000, limit));
        synchronized (lock) {
            List<String> terms = readUnsafe();
            if (terms.isEmpty()) {
                return List.of();
            }
            if (terms.size() <= safeLimit) {
                return terms;
            }
            return terms.subList(0, safeLimit);
        }
    }

    private List<String> readUnsafe() {
        try {
            if (!Files.isRegularFile(filePath)) {
                return List.of();
            }
            LinkedHashSet<String> out = new LinkedHashSet<>();
            for (String line : Files.readAllLines(filePath, StandardCharsets.UTF_8)) {
                String normalized = normalizeTerm(line);
                if (!normalized.isBlank()) {
                    out.add(normalized);
                }
            }
            return List.copyOf(out);
        } catch (Exception e) {
            return List.of();
        }
    }

    private void writeUnsafe(List<String> values) {
        try {
            Path parent = filePath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.write(filePath, values, StandardCharsets.UTF_8);
        } catch (Exception ignored) {
        }
    }

    private static Set<String> normalizeTerms(Collection<String> terms) {
        if (terms == null || terms.isEmpty()) {
            return Set.of();
        }
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String term : terms) {
            String normalized = normalizeTerm(term);
            if (!normalized.isBlank()) {
                out.add(normalized);
            }
        }
        return out;
    }

    private static String normalizeTerm(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String normalized = Normalizer.normalize(raw, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}\\s]+", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return normalized;
    }
}
