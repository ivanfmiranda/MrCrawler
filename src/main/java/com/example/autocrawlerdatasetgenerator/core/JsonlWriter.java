package com.example.autocrawlerdatasetgenerator.core;

import com.example.autocrawlerdatasetgenerator.model.DatasetLine;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

public class JsonlWriter {
    private final ObjectMapper mapper = new ObjectMapper();

    public BufferedWriter open(String outputPath) throws IOException {
        Path path = Path.of(outputPath);
        Path parent = path.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        return Files.newBufferedWriter(
                path,
                StandardCharsets.UTF_8,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE
        );
    }

    public void write(BufferedWriter writer, DatasetLine line) throws IOException {
        writer.write(mapper.writeValueAsString(line));
        writer.newLine();
    }

    public void writeAny(BufferedWriter writer, Object line) throws IOException {
        writer.write(mapper.writeValueAsString(line));
        writer.newLine();
    }
}
