package tools.dataset;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class DatasetTextHeuristics {
    private static final Pattern PRICE_PATTERN = Pattern.compile("(?i)r\\$\\s?\\d");
    private static final Pattern YEAR_PATTERN = Pattern.compile("\\b(19\\d{2}|20\\d{2})\\b");
    private static final Pattern SKU_PATTERN = Pattern.compile("\\b[A-Z0-9\\-]{6,}\\b");
    private static final Pattern TOKEN_PATTERN = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N}\\-]{1,}");
    private static final Pattern PLACEHOLDER_WRAPPED_PATTERN = Pattern.compile("--[A-Z0-9_]{6,}--");
    private static final Pattern PLACEHOLDER_TOKEN_PATTERN = Pattern.compile("\\b[A-Z][A-Z0-9_]{5,}\\b");
    private static final Pattern MORE_DETAILS_PATTERN = Pattern.compile("(?i)mais detalhes");
    private static final Set<String> NAV_HINTS = Set.of(
            "home", "menu", "categorias", "categoria", "contato", "entrar", "cadastrar",
            "carrinho", "minha conta", "meus pedidos", "ofertas", "promocoes", "marcas"
    );
    private static final Set<String> STOP_CHUNK_PROMO_HINTS = Set.of(
            "promocao", "promocoes", "oferta", "ofertas", "cupom", "desconto", "black friday",
            "mais vendidos", "newsletter", "cadastre-se", "cadastre se", "assine", "compre agora",
            "frete gratis", "lancamento", "lancamentos", "siga-nos", "siga nos"
    );

    private DatasetTextHeuristics() {
    }

    public static String normalizeForSearch(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFD);
        normalized = normalized.replaceAll("\\p{M}+", "");
        return normalized.toLowerCase(Locale.ROOT);
    }

    public static String safe(String text) {
        return text == null ? "" : text;
    }

    public static String compactWhitespace(String text) {
        if (text == null) {
            return "";
        }
        return text.replaceAll("\\s+", " ").trim();
    }

    public static String preview(String text, int maxChars) {
        String value = compactWhitespace(text);
        if (value.length() <= Math.max(0, maxChars)) {
            return value;
        }
        int limit = Math.max(0, maxChars);
        return value.substring(0, limit) + "...";
    }

    public static boolean containsAny(String normalizedText, Collection<String> needles) {
        if (normalizedText == null || normalizedText.isBlank() || needles == null || needles.isEmpty()) {
            return false;
        }
        for (String needle : needles) {
            if (needle == null || needle.isBlank()) {
                continue;
            }
            if (normalizedText.contains(normalizeForSearch(needle))) {
                return true;
            }
        }
        return false;
    }

    public static int countMatches(Pattern pattern, String text) {
        if (pattern == null || text == null || text.isBlank()) {
            return 0;
        }
        int count = 0;
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    public static boolean hasPrice(String text) {
        return PRICE_PATTERN.matcher(safe(text)).find();
    }

    public static boolean hasYear(String text) {
        return YEAR_PATTERN.matcher(safe(text)).find();
    }

    public static boolean hasSkuCode(String text) {
        return SKU_PATTERN.matcher(safe(text)).find();
    }

    public static List<String> detectYears(String text) {
        LinkedHashSet<String> years = new LinkedHashSet<>();
        Matcher matcher = YEAR_PATTERN.matcher(safe(text));
        while (matcher.find()) {
            String year = matcher.group(1);
            if (year == null || year.isBlank()) {
                continue;
            }
            int parsed = Integer.parseInt(year);
            if (parsed >= 1950 && parsed <= 2035) {
                years.add(year);
            }
        }
        return List.copyOf(years);
    }

    public static int countPlaceholders(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        int wrapped = countMatches(PLACEHOLDER_WRAPPED_PATTERN, text);
        int tokenized = 0;
        Matcher matcher = PLACEHOLDER_TOKEN_PATTERN.matcher(text);
        while (matcher.find()) {
            String token = matcher.group();
            if (token != null && token.contains("_")) {
                tokenized++;
            }
        }
        return Math.max(wrapped, tokenized);
    }

    public static boolean hasStrongTemplateNoise(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        int wrapped = countMatches(PLACEHOLDER_WRAPPED_PATTERN, text);
        int placeholders = countPlaceholders(text);
        return wrapped >= 2 || placeholders >= 4;
    }

    public static int countPipes(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '|') {
                count++;
            }
        }
        return count;
    }

    public static boolean looksLikeMenu(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        String normalized = normalizeForSearch(text);
        int separators = countPipes(text);
        separators += countMatches(Pattern.compile("\\s>\\s"), text);
        separators += countMatches(Pattern.compile("\\s/\\s"), text);

        String[] segments = text.split("[|>\\n]");
        int nonEmpty = 0;
        int shortSegments = 0;
        int navHints = 0;
        for (String segment : segments) {
            String compact = compactWhitespace(segment);
            if (compact.isBlank()) {
                continue;
            }
            nonEmpty++;
            int words = compact.split("\\s+").length;
            if (words <= 4) {
                shortSegments++;
            }
        }
        for (String hint : NAV_HINTS) {
            if (normalized.contains(hint)) {
                navHints++;
            }
        }

        if (nonEmpty == 0) {
            return false;
        }
        double shortRatio = shortSegments / (double) nonEmpty;
        return (separators >= 4 && shortRatio >= 0.60d)
                || (separators >= 2 && shortRatio >= 0.70d && navHints >= 3);
    }

    public static boolean looksLikePureMenu(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        if (hasPrice(text)) {
            return false;
        }
        String[] tokens = compactWhitespace(text).split("\\s+");
        if (tokens.length < 12) {
            return false;
        }
        int shortWords = 0;
        for (String token : tokens) {
            if (token.length() <= 4) {
                shortWords++;
            }
        }
        double shortRatio = shortWords / (double) tokens.length;
        return looksLikeMenu(text) && countPipes(text) >= 6 && shortRatio >= 0.68d;
    }

    public static boolean looksLikeFooter(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        String normalized = normalizeForSearch(text);
        int hits = 0;
        if (normalized.contains("todos os direitos")) {
            hits++;
        }
        if (normalized.contains("copyright") || text.contains("©")) {
            hits++;
        }
        if (normalized.contains("atendimento") || normalized.contains("fale conosco")) {
            hits++;
        }
        if (normalized.contains("endereco") || normalized.contains("rua ") || normalized.contains("av.")) {
            hits++;
        }
        if (normalized.contains("cnpj") || normalized.contains("razao social")) {
            hits++;
        }
        return hits >= 2;
    }

    public static boolean looksLikeStopChunk(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        String normalized = normalizeForSearch(text);
        int promoHits = 0;
        for (String hint : STOP_CHUNK_PROMO_HINTS) {
            if (normalized.contains(hint)) {
                promoHits++;
            }
        }
        int moreDetailsRepeats = countMatches(MORE_DETAILS_PATTERN, text);
        boolean footer = looksLikeFooter(text);
        boolean weakStructuredSignal = !hasYear(text) && !hasSkuCode(text);

        if (footer && weakStructuredSignal) {
            return true;
        }
        if (promoHits >= 4 && weakStructuredSignal) {
            return true;
        }
        if (promoHits >= 3 && moreDetailsRepeats >= 3 && weakStructuredSignal) {
            return true;
        }
        return moreDetailsRepeats >= 6 && weakStructuredSignal;
    }

    public static boolean looksLikeArticle(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        String compact = compactWhitespace(text);
        if (compact.length() < 280) {
            return false;
        }
        int sentenceEndings = countMatches(Pattern.compile("[\\.!?]"), compact);
        int commas = countMatches(Pattern.compile(","), compact);
        return sentenceEndings >= 2 && commas >= 1 && !looksLikeMenu(compact);
    }

    public static boolean isVeryShort(String text) {
        return compactWhitespace(text).length() < 120;
    }

    public static boolean isRepetitive(String text) {
        List<String> tokens = tokenizeForFrequency(text);
        if (tokens.size() < 16) {
            return false;
        }
        Set<String> unique = new LinkedHashSet<>(tokens);
        double uniqueRatio = unique.size() / (double) tokens.size();
        if (uniqueRatio < 0.45d) {
            return true;
        }
        int maxFrequency = 0;
        for (String token : unique) {
            int frequency = 0;
            for (String observed : tokens) {
                if (token.equals(observed)) {
                    frequency++;
                }
            }
            maxFrequency = Math.max(maxFrequency, frequency);
        }
        double concentration = maxFrequency / (double) tokens.size();
        return concentration >= 0.18d;
    }

    public static List<String> suspiciousReasons(String text) {
        List<String> reasons = new ArrayList<>();
        if (isVeryShort(text)) {
            reasons.add("very_short");
        }
        if (hasStrongTemplateNoise(text)) {
            reasons.add("template_placeholder");
        }
        if (looksLikePureMenu(text)) {
            reasons.add("pure_menu");
        }
        if (isRepetitive(text)) {
            reasons.add("repetitive");
        }
        if (looksLikeStopChunk(text)) {
            reasons.add("stop_chunk");
        }
        return reasons;
    }

    public static List<String> tokenizeForFrequency(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String normalized = normalizeForSearch(text);
        List<String> out = new ArrayList<>();
        Matcher matcher = TOKEN_PATTERN.matcher(normalized);
        while (matcher.find()) {
            String token = matcher.group();
            if (token == null || token.isBlank()) {
                continue;
            }
            if (token.length() < 3) {
                continue;
            }
            out.add(token);
        }
        return out;
    }

    public static String normalizeForDedupe(String text) {
        String normalized = normalizeForSearch(compactWhitespace(text));
        if (normalized.isBlank()) {
            return "";
        }
        normalized = normalized.replaceAll("[^a-z0-9]+", " ").trim();
        normalized = normalized.replaceAll("\\s+", " ");
        if (normalized.length() > 1200) {
            normalized = normalized.substring(0, 1200);
        }
        return normalized;
    }

    public static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] input = value == null ? new byte[0] : value.getBytes(StandardCharsets.UTF_8);
            byte[] hash = digest.digest(input);
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(value == null ? 0 : value.hashCode());
        }
    }
}
