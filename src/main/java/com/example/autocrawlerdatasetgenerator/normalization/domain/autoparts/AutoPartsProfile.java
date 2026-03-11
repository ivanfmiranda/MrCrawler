package com.example.autocrawlerdatasetgenerator.normalization.domain.autoparts;

import com.example.autocrawlerdatasetgenerator.normalization.core.interfaces.NormalizationExtractor;
import com.example.autocrawlerdatasetgenerator.normalization.core.interfaces.NormalizationProfile;
import com.example.autocrawlerdatasetgenerator.normalization.core.interfaces.NormalizationValidator;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class AutoPartsProfile implements NormalizationProfile {
    private final List<NormalizationExtractor> extractors;
    private final List<NormalizationValidator> validators;

    public AutoPartsProfile(
            AutoPartsDomExtractor domExtractor,
            AutoPartsRegexExtractor regexExtractor,
            AutoPartsLlmOptionalExtractor llmOptionalExtractor,
            AutoPartsPartValidator partValidator,
            AutoPartsVehicleValidator vehicleValidator,
            AutoPartsCompatibilityValidator compatibilityValidator
    ) {
        this.extractors = List.of(domExtractor, regexExtractor, llmOptionalExtractor);
        this.validators = List.of(partValidator, vehicleValidator, compatibilityValidator);
    }

    @Override
    public String id() {
        return "autoparts";
    }

    @Override
    public List<NormalizationExtractor> extractors() {
        return extractors;
    }

    @Override
    public List<NormalizationValidator> validators() {
        return validators;
    }
}
