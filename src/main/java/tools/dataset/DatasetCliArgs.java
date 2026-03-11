package tools.dataset;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public final class DatasetCliArgs {
    private final Map<String, String> values;

    private DatasetCliArgs(Map<String, String> values) {
        this.values = values;
    }

    public static DatasetCliArgs parse(String[] args) {
        Map<String, String> out = new LinkedHashMap<>();
        if (args == null || args.length == 0) {
            return new DatasetCliArgs(out);
        }

        for (int i = 0; i < args.length; i++) {
            String token = safe(args[i]);
            if (!token.startsWith("--")) {
                continue;
            }
            String body = token.substring(2).trim();
            if (body.isBlank()) {
                continue;
            }
            int eq = body.indexOf('=');
            if (eq > 0) {
                String key = normalizeKey(body.substring(0, eq));
                String value = body.substring(eq + 1).trim();
                out.put(key, value);
                continue;
            }

            String key = normalizeKey(body);
            String value = "true";
            if (i + 1 < args.length && !safe(args[i + 1]).startsWith("--")) {
                value = safe(args[++i]).trim();
            }
            out.put(key, value);
        }
        return new DatasetCliArgs(out);
    }

    public boolean has(String name) {
        return values.containsKey(normalizeKey(name));
    }

    public String getString(String name, String fallback) {
        String value = values.get(normalizeKey(name));
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return value.trim();
    }

    public Path requirePath(String name) {
        String value = getString(name, "");
        if (value.isBlank()) {
            throw new IllegalArgumentException("Missing required argument --" + normalizeKey(name));
        }
        return Path.of(value);
    }

    public Path getPath(String name, Path fallback) {
        String value = getString(name, "");
        if (value.isBlank()) {
            return fallback;
        }
        return Path.of(value);
    }

    public int getInt(String name, int fallback) {
        String raw = getString(name, "");
        if (raw.isBlank()) {
            return fallback;
        }
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    public double getDouble(String name, double fallback) {
        String raw = getString(name, "");
        if (raw.isBlank()) {
            return fallback;
        }
        try {
            return Double.parseDouble(raw);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    public boolean getBoolean(String name, boolean fallback) {
        String raw = getString(name, "");
        if (raw.isBlank()) {
            return fallback;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        if ("1".equals(normalized) || "true".equals(normalized) || "yes".equals(normalized) || "on".equals(normalized)) {
            return true;
        }
        if ("0".equals(normalized) || "false".equals(normalized) || "no".equals(normalized) || "off".equals(normalized)) {
            return false;
        }
        return fallback;
    }

    private static String normalizeKey(String value) {
        return safe(value).trim().toLowerCase(Locale.ROOT);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
