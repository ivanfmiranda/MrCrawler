package com.example.autocrawlerdatasetgenerator.normalization.domain.autoparts;

import com.example.autocrawlerdatasetgenerator.normalization.core.entities.AttributeMap;
import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Entity;
import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Relation;
import com.example.autocrawlerdatasetgenerator.normalization.core.interfaces.NormalizationExtractor;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.ExtractionBatch;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationInput;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.Set;

@Component
public class AutoPartsRegexExtractor implements NormalizationExtractor {
    @Override
    public String id() {
        return "regex";
    }

    @Override
    public boolean supports(NormalizationInput input) {
        return input != null && !input.safeText().isBlank();
    }

    @Override
    public ExtractionBatch extract(NormalizationInput input) {
        String text = input == null ? "" : input.safeText();
        if (text.isBlank()) {
            return ExtractionBatch.empty();
        }

        ExtractionBatch out = ExtractionBatch.empty();
        String ean = AutoPartsHeuristics.firstEan(text);
        String code = AutoPartsHeuristics.firstCode(text);
        String brand = AutoPartsHeuristics.firstBrand(text);
        String yearRange = AutoPartsHeuristics.firstYearRange(text);

        Entity part = Entity.of(AutoPartsEntityTypes.PART, input.url(), id());
        part.attributes()
                .put("title", input.title())
                .put("ean", ean)
                .put("code", code)
                .put("brand", brand)
                .put("source", "regex");
        part.setConfidence(0.68d);
        out.addEntity(part);

        Set<String> models = new LinkedHashSet<>(AutoPartsHeuristics.models(text));
        for (String model : models) {
            Entity vehicle = Entity.of(AutoPartsEntityTypes.VEHICLE, input.url(), id());
            vehicle.attributes()
                    .put("model", model)
                    .put("yearRange", yearRange)
                    .put("source", "regex");
            vehicle.setConfidence(0.62d);
            out.addEntity(vehicle);

            Entity compatibility = Entity.of(AutoPartsEntityTypes.COMPATIBILITY, input.url(), id());
            compatibility.attributes()
                    .put("partRef", part.id())
                    .put("vehicleRef", vehicle.id())
                    .put("model", model)
                    .put("yearRange", yearRange);
            compatibility.setConfidence(0.60d);
            out.addEntity(compatibility);

            out.addRelation(new Relation(
                    part.id(),
                    vehicle.id(),
                    "COMPATIBLE_WITH",
                    AttributeMap.of().put("evidence", "regex"),
                    0.63d
            ));
        }
        return out;
    }
}
