package com.example.autocrawlerdatasetgenerator.normalization.core.interfaces;

import java.util.List;

public interface NormalizationProfile {
    String id();

    List<NormalizationExtractor> extractors();

    List<NormalizationValidator> validators();
}
