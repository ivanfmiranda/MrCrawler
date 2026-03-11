package com.example.autocrawlerdatasetgenerator.normalization.domain.autoparts;

import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Entity;
import com.example.autocrawlerdatasetgenerator.normalization.core.interfaces.NormalizationValidator;
import com.example.autocrawlerdatasetgenerator.normalization.core.interfaces.ValidationOutcome;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationInput;
import org.springframework.stereotype.Component;

@Component
public class AutoPartsVehicleValidator implements NormalizationValidator {
    @Override
    public String id() {
        return "autoparts_vehicle_validator";
    }

    @Override
    public boolean supports(Entity entity) {
        return entity != null && AutoPartsEntityTypes.VEHICLE.equalsIgnoreCase(entity.type());
    }

    @Override
    public ValidationOutcome validate(Entity entity, NormalizationInput input) {
        String model = entity.attributes().getString("model").orElse("").trim();
        if (model.isBlank()) {
            return ValidationOutcome.error("vehicle_model_missing");
        }
        return ValidationOutcome.info();
    }
}
