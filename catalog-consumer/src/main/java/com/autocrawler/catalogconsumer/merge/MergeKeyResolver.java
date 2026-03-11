package com.autocrawler.catalogconsumer.merge;

import com.autocrawler.catalogconsumer.domain.enums.CodeType;
import com.autocrawler.catalogconsumer.ingest.CodeSignal;
import com.autocrawler.catalogconsumer.ingest.DiscoverRecord;
import com.autocrawler.catalogconsumer.util.CodeUtils;
import com.autocrawler.catalogconsumer.util.StableHash;
import com.autocrawler.catalogconsumer.util.TextNormalizer;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

@Component
public class MergeKeyResolver {
    public record MergeKey(String key, String reason, String normalizedTitle) {
    }

    public MergeKey resolve(DiscoverRecord record) {
        List<KeyCandidate> candidates = new ArrayList<>();
        for (CodeSignal code : record.getCodes()) {
            CodeType type = CodeUtils.mapType(code.getType());
            String value = CodeUtils.normalizeCodeValue(type, code.getValue());
            String brand = TextNormalizer.normalizeToken(code.getBrand());
            if (value.isBlank()) {
                continue;
            }
            if (type == CodeType.GTIN || type == CodeType.EAN) {
                if (CodeUtils.isValidGtin(value)) {
                    candidates.add(new KeyCandidate(1, "S:GTIN:" + value, "strong_gtin"));
                }
            } else if (type == CodeType.OEM) {
                candidates.add(new KeyCandidate(2, "S:OEM:" + value, "strong_oem"));
            } else if ((type == CodeType.MPN || type == CodeType.SKU || type == CodeType.MANUFACTURER)
                    && !brand.isBlank()
                    && CodeUtils.hasLetterAndDigit(value)) {
                candidates.add(new KeyCandidate(3, "S:" + type.name() + ":" + brand + ":" + value, "strong_brand_code"));
            }
        }

        if (!candidates.isEmpty()) {
            candidates.sort(Comparator.comparingInt(KeyCandidate::priority).thenComparing(KeyCandidate::key));
            KeyCandidate selected = candidates.get(0);
            return new MergeKey(selected.key(), selected.reason(), normalizeTitle(record));
        }

        String brand = pickBrand(record);
        String normalizedTitle = normalizeTitle(record);
        if (!brand.isBlank() && !normalizedTitle.isBlank()) {
            String titleHash = StableHash.sha256Hex(normalizedTitle).substring(0, 24);
            return new MergeKey("M:" + brand + ":" + titleHash, "medium_brand_title", normalizedTitle);
        }

        String weak = normalizedTitle;
        if (weak.isBlank()) {
            weak = TextNormalizer.normalizeSearch(record.getChunk());
        }
        if (weak.length() > 240) {
            weak = weak.substring(0, 240);
        }
        if (weak.isBlank()) {
            weak = "empty_record";
        }
        return new MergeKey("W:" + StableHash.sha256Hex(weak).substring(0, 24), "weak_text_hash", normalizedTitle);
    }

    public String pickBrand(DiscoverRecord record) {
        if (record == null) {
            return "";
        }
        if (!record.getVehicleBrands().isEmpty()) {
            return TextNormalizer.normalizeToken(record.getVehicleBrands().get(0));
        }
        if (!record.getBrandMentions().isEmpty()) {
            return TextNormalizer.normalizeToken(record.getBrandMentions().get(0));
        }
        return "";
    }

    public String normalizeTitle(DiscoverRecord record) {
        String title = TextNormalizer.normalizeSearch(record == null ? "" : record.getTitle());
        if (title.isBlank()) {
            title = TextNormalizer.normalizeSearch(record == null ? "" : record.getChunk());
        }
        title = title.replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
        if (title.length() > 320) {
            title = title.substring(0, 320);
        }
        return title;
    }

    private record KeyCandidate(int priority, String key, String reason) {
    }
}
