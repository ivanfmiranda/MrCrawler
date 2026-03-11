package com.example.autocrawlerdatasetgenerator.normalization.domain.autoparts;

import com.example.autocrawlerdatasetgenerator.normalization.core.entities.AttributeMap;
import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Entity;
import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Relation;
import com.example.autocrawlerdatasetgenerator.normalization.core.interfaces.NormalizationExtractor;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.ExtractionBatch;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationInput;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.Set;

@Component
public class AutoPartsDomExtractor implements NormalizationExtractor {
    @Override
    public String id() {
        return "dom";
    }

    @Override
    public boolean supports(NormalizationInput input) {
        return input != null && input.isHtml();
    }

    @Override
    public ExtractionBatch extract(NormalizationInput input) {
        ExtractionBatch out = ExtractionBatch.empty();
        if (input == null || input.rawHtml() == null || input.rawHtml().isBlank()) {
            return out;
        }

        Document doc = Jsoup.parse(input.rawHtml(), input.url());
        String title = firstNonBlank(
                text(doc.selectFirst("h1")),
                text(doc.selectFirst("meta[property=og:title]")),
                doc.title(),
                input.title()
        );
        String bodyText = doc.text();
        String brand = firstNonBlank(
                text(doc.selectFirst("[itemprop=brand]")),
                text(doc.selectFirst(".brand")),
                AutoPartsHeuristics.firstBrand(bodyText)
        );
        String ean = AutoPartsHeuristics.firstEan(bodyText);
        String code = firstNonBlank(
                text(doc.selectFirst("[itemprop=sku]")),
                text(doc.selectFirst(".sku")),
                AutoPartsHeuristics.firstCode(bodyText)
        );

        Entity part = Entity.of(AutoPartsEntityTypes.PART, input.url(), id());
        part.attributes()
                .put("title", title)
                .put("brand", brand)
                .put("ean", ean)
                .put("code", code)
                .put("source", "dom");
        part.setConfidence(0.78d);
        out.addEntity(part);

        Set<String> models = new LinkedHashSet<>(AutoPartsHeuristics.models(bodyText));
        for (Element li : doc.select(".compatibility li, .applications li, table tr")) {
            String rowText = li.text();
            if (rowText == null || rowText.isBlank()) {
                continue;
            }
            models.addAll(AutoPartsHeuristics.models(rowText));
        }

        String yearRange = AutoPartsHeuristics.firstYearRange(bodyText);
        for (String model : models) {
            Entity vehicle = Entity.of(AutoPartsEntityTypes.VEHICLE, input.url(), id());
            vehicle.attributes()
                    .put("model", model)
                    .put("yearRange", yearRange)
                    .put("source", "dom");
            vehicle.setConfidence(0.72d);
            out.addEntity(vehicle);

            Entity compatibility = Entity.of(AutoPartsEntityTypes.COMPATIBILITY, input.url(), id());
            compatibility.attributes()
                    .put("partRef", part.id())
                    .put("vehicleRef", vehicle.id())
                    .put("model", model)
                    .put("yearRange", yearRange);
            compatibility.setConfidence(0.70d);
            out.addEntity(compatibility);

            out.addRelation(new Relation(
                    part.id(),
                    vehicle.id(),
                    "COMPATIBLE_WITH",
                    AttributeMap.of().put("evidence", "dom"),
                    0.74d
            ));
            out.addRelation(new Relation(
                    compatibility.id(),
                    part.id(),
                    "DESCRIBES_PART",
                    AttributeMap.of(),
                    0.70d
            ));
            out.addRelation(new Relation(
                    compatibility.id(),
                    vehicle.id(),
                    "DESCRIBES_VEHICLE",
                    AttributeMap.of(),
                    0.70d
            ));
        }
        return out;
    }

    private static String text(Element element) {
        return element == null ? "" : element.text();
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return "";
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return "";
    }
}
