package tools.dataset.evaluation;

import tools.dataset.ContentType;

import java.util.List;
import java.util.Objects;

public final class GoldenExample {
    private final String id;
    private final ExpectedFields expected;

    public GoldenExample(String id, ExpectedFields expected) {
        this.id = id == null ? "" : id.trim();
        this.expected = Objects.requireNonNull(expected, "expected");
    }

    public String id() {
        return id;
    }

    public ExpectedFields expected() {
        return expected;
    }

    public static final class ExpectedFields {
        private final String brand;
        private final Integer yearStart;
        private final Integer yearEnd;
        private final String partKeyword;
        private final List<String> partKeywords;
        private final List<String> forbidBrands;
        private final ContentType contentType;

        public ExpectedFields(
                String brand,
                Integer yearStart,
                Integer yearEnd,
                String partKeyword,
                List<String> partKeywords,
                List<String> forbidBrands,
                ContentType contentType
        ) {
            this.brand = normalizeNullable(brand);
            this.yearStart = yearStart;
            this.yearEnd = yearEnd;
            this.partKeyword = normalizeNullable(partKeyword);
            this.partKeywords = normalizeKeywords(partKeywords, this.partKeyword);
            this.forbidBrands = normalizeKeywords(forbidBrands, null);
            this.contentType = Objects.requireNonNull(contentType, "contentType");
        }

        public ExpectedFields(
                String brand,
                Integer yearStart,
                Integer yearEnd,
                String partKeyword,
                ContentType contentType
        ) {
            this(brand, yearStart, yearEnd, partKeyword, null, null, contentType);
        }

        public ExpectedFields(
                String brand,
                Integer yearStart,
                Integer yearEnd,
                String partKeyword,
                List<String> partKeywords,
                ContentType contentType
        ) {
            this(brand, yearStart, yearEnd, partKeyword, partKeywords, null, contentType);
        }

        public String brand() {
            return brand;
        }

        public Integer yearStart() {
            return yearStart;
        }

        public Integer yearEnd() {
            return yearEnd;
        }

        public String partKeyword() {
            return partKeyword;
        }

        public List<String> partKeywords() {
            return partKeywords;
        }

        public List<String> forbidBrands() {
            return forbidBrands;
        }

        public ContentType contentType() {
            return contentType;
        }

        public boolean expectsBrand() {
            return brand != null && !brand.isBlank();
        }

        public boolean expectsYearRange() {
            return yearStart != null || yearEnd != null;
        }

        public boolean expectsPartKeyword() {
            return partKeywords != null && !partKeywords.isEmpty();
        }

        private static String normalizeNullable(String value) {
            if (value == null) {
                return null;
            }
            String trimmed = value.trim();
            return trimmed.isBlank() ? null : trimmed;
        }

        private static List<String> normalizeKeywords(List<String> values, String fallbackSingle) {
            java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
            if (values != null) {
                for (String value : values) {
                    String normalized = normalizeNullable(value);
                    if (normalized == null) {
                        continue;
                    }
                    out.add(normalized);
                }
            }
            String fallback = normalizeNullable(fallbackSingle);
            if (fallback != null) {
                out.add(fallback);
            }
            return List.copyOf(out);
        }
    }
}
