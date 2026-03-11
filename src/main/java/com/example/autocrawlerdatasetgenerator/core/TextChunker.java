package com.example.autocrawlerdatasetgenerator.core;

import java.util.ArrayList;
import java.util.List;

public class TextChunker {

    public List<String> chunk(String text, int targetChars, int overlapChars) {
        String normalized = text == null ? "" : text.trim();
        if (normalized.isBlank()) {
            return List.of();
        }

        int safeTarget = Math.max(50, targetChars);
        int safeOverlap = Math.min(Math.max(0, overlapChars), safeTarget - 1);

        List<String> chunks = new ArrayList<>();
        int start = 0;
        int length = normalized.length();

        while (start < length) {
            int tentativeEnd = Math.min(length, start + safeTarget);
            int end = findBoundary(normalized, start, tentativeEnd);
            if (end <= start) {
                end = tentativeEnd;
            }

            String chunk = normalized.substring(start, end).trim();
            if (!chunk.isBlank()) {
                chunks.add(chunk);
            }

            if (end >= length) {
                break;
            }

            int nextStart = end - safeOverlap;
            start = nextStart > start ? nextStart : end;
        }

        return chunks;
    }

    private int findBoundary(String text, int start, int tentativeEnd) {
        if (tentativeEnd >= text.length()) {
            return tentativeEnd;
        }

        int searchFrom = Math.max(start, tentativeEnd - 120);
        for (int i = tentativeEnd; i >= searchFrom; i--) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c) || c == '.' || c == '!' || c == '?') {
                return i;
            }
        }
        return tentativeEnd;
    }
}
