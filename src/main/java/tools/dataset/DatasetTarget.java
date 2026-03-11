package tools.dataset;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.Collections;

public enum DatasetTarget {
    GENERIC_CATALOG("generic-catalog"),
    MARKETPLACE_ML("marketplace-ml");

    private final String token;

    DatasetTarget(String token) {
        this.token = token;
    }

    public String token() {
        return token;
    }

    public static Set<DatasetTarget> parseCsv(String raw) {
        if (raw == null || raw.isBlank()) {
            return Set.of(GENERIC_CATALOG);
        }
        LinkedHashSet<DatasetTarget> out = new LinkedHashSet<>();
        String[] parts = raw.split("[,;\\s]+");
        for (String part : parts) {
            DatasetTarget target = fromToken(part);
            if (target != null) {
                out.add(target);
            }
        }
        if (out.isEmpty()) {
            out.add(GENERIC_CATALOG);
        }
        return Collections.unmodifiableSet(out);
    }

    public static DatasetTarget fromToken(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        for (DatasetTarget value : values()) {
            if (value.token.equals(normalized)) {
                return value;
            }
        }
        return null;
    }
}
