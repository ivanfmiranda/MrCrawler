package com.example.autocrawlerdatasetgenerator.normalization.domain.autoparts;

import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Entity;
import com.example.autocrawlerdatasetgenerator.normalization.core.interfaces.NormalizationValidator;
import com.example.autocrawlerdatasetgenerator.normalization.core.interfaces.ValidationOutcome;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationInput;
import org.springframework.stereotype.Component;

@Component
public class AutoPartsCompatibilityValidator implements NormalizationValidator {
    @Override
    public String id() {
        return "autoparts_compatibility_validator";
    }

    @Override
    public boolean supports(Entity entity) {
        return entity != null && AutoPartsEntityTypes.COMPATIBILITY.equalsIgnoreCase(entity.type());
    }

    @Override
    public ValidationOutcome validate(Entity entity, NormalizationInput input) {
        String partRef = entity.attributes().getString("partRef").orElse("").trim();
        String vehicleRef = entity.attributes().getString("vehicleRef").orElse("").trim();
        String model = entity.attributes().getString("model").orElse("").trim();
        if (partRef.isBlank() || vehicleRef.isBlank()) {
            return ValidationOutcome.error("compatibility_without_refs");
        }
        if (model.isBlank()) {
            return ValidationOutcome.warn(0.85d, "compatibility_model_missing");
        }
        return ValidationOutcome.info();
    }
}
