package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.model.AdminInstanceInfo;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

@Service
public class AdminInstanceInfoService {
    private final Environment environment;
    private final String buildHash;

    public AdminInstanceInfoService(Environment environment) {
        this.environment = environment;
        this.buildHash = resolveBuildHash(environment);
    }

    public AdminInstanceInfo currentInfo() {
        String instanceName = firstNonBlank(
                environment.getProperty("crawler.instance.name"),
                "engine-a"
        );
        String port = firstNonBlank(
                environment.getProperty("local.server.port"),
                environment.getProperty("server.port"),
                "8080"
        );
        boolean metadataEnabled = Boolean.parseBoolean(
                firstNonBlank(environment.getProperty("crawler.metadata.enabled"), "false")
        );
        String databaseName = metadataEnabled
                ? extractDatabaseName(environment.getProperty("crawler.metadata.jdbc-url"))
                : "metadata-disabled";
        if (databaseName.isBlank()) {
            databaseName = metadataEnabled ? "unknown-db" : "metadata-disabled";
        }
        return new AdminInstanceInfo(instanceName, port, databaseName, buildHash);
    }

    private static String extractDatabaseName(String jdbcUrl) {
        String raw = safe(jdbcUrl);
        if (raw.isBlank()) {
            return "";
        }
        int slashIndex = raw.lastIndexOf('/');
        if (slashIndex < 0 || slashIndex + 1 >= raw.length()) {
            return "";
        }
        String tail = raw.substring(slashIndex + 1);
        int queryIndex = tail.indexOf('?');
        if (queryIndex >= 0) {
            tail = tail.substring(0, queryIndex);
        }
        return safe(tail);
    }

    private static String resolveBuildHash(Environment environment) {
        String fromProperty = firstNonBlank(
                environment.getProperty("build.git-hash"),
                environment.getProperty("git.commit.id.abbrev"),
                environment.getProperty("git.commit.id"),
                System.getenv("BUILD_GIT_HASH"),
                System.getenv("GIT_COMMIT")
        );
        if (!fromProperty.isBlank()) {
            return fromProperty;
        }
        String fromGitHead = readGitHeadHash();
        return fromGitHead.isBlank() ? "unknown" : fromGitHead;
    }

    private static String readGitHeadHash() {
        Path gitDir = locateGitDirectory(Path.of("").toAbsolutePath().normalize(), 6);
        if (gitDir == null) {
            return "";
        }
        try {
            Path headFile = gitDir.resolve("HEAD");
            if (!Files.exists(headFile)) {
                return "";
            }
            String head = safe(Files.readString(headFile, StandardCharsets.UTF_8));
            if (head.startsWith("ref:")) {
                String refPath = safe(head.substring(4));
                if (refPath.isBlank()) {
                    return "";
                }
                Path refFile = gitDir.resolve(refPath);
                if (!Files.exists(refFile)) {
                    return "";
                }
                return safe(Files.readString(refFile, StandardCharsets.UTF_8));
            }
            return head;
        } catch (IOException e) {
            return "";
        }
    }

    private static Path locateGitDirectory(Path start, int maxParents) {
        Path cursor = start;
        for (int i = 0; i <= maxParents && cursor != null; i++) {
            Path dotGit = cursor.resolve(".git");
            if (Files.isDirectory(dotGit)) {
                return dotGit;
            }
            if (Files.isRegularFile(dotGit)) {
                try {
                    String text = safe(Files.readString(dotGit, StandardCharsets.UTF_8));
                    String prefix = "gitdir:";
                    if (text.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                        String gitDirValue = safe(text.substring(prefix.length()));
                        if (!gitDirValue.isBlank()) {
                            Path maybe = cursor.resolve(gitDirValue).normalize();
                            if (Files.isDirectory(maybe)) {
                                return maybe;
                            }
                        }
                    }
                } catch (IOException ignored) {
                    // best effort only
                }
            }
            cursor = cursor.getParent();
        }
        return null;
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return "";
        }
        for (String value : values) {
            String normalized = safe(value);
            if (!normalized.isBlank()) {
                return normalized;
            }
        }
        return "";
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
