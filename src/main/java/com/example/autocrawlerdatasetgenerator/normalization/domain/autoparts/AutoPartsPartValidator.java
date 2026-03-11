package com.example.autocrawlerdatasetgenerator.normalization.domain.autoparts;

import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Entity;
import com.example.autocrawlerdatasetgenerator.normalization.core.interfaces.NormalizationValidator;
import com.example.autocrawlerdatasetgenerator.normalization.core.interfaces.ValidationOutcome;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationInput;
import org.springframework.stereotype.Component;

@Component
public class AutoPartsPartValidator implements NormalizationValidator {
    @Override
    public String id() {
        return "autoparts_part_validator";
    }

    @Override
    public boolean supports(Entity entity) {
        return entity != null && AutoPartsEntityTypes.PART.equalsIgnoreCase(entity.type());
    }

    @Override
    public ValidationOutcome validate(Entity entity, NormalizationInput input) {
        String title = entity.attributes().getString("title").orElse("").trim();
        String ean = entity.attributes().getString("ean").orElse("").trim();
        String code = entity.attributes().getString("code").orElse("").trim();
        String brand = entity.attributes().getString("brand").orElse("").trim();

        if (title.isBlank() && ean.isBlank() && code.isBlank()) {
            return ValidationOutcome.error("part_without_title_and_identifiers");
        }
        if (!ean.isBlank() && (ean.length() < 8 || ean.length() > 14)) {
            return ValidationOutcome.warn(0.75d, "part_ean_length_unusual");
        }
        if (brand.isBlank()) {
            return ValidationOutcome.warn(0.90d, "part_brand_missing");
        }
        return ValidationOutcome.info();
    }
}
