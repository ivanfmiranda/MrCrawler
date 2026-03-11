package com.autocrawler.catalogconsumer.merge;

import com.autocrawler.catalogconsumer.ingest.CodeSignal;
import com.autocrawler.catalogconsumer.ingest.DiscoverRecord;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class MergeKeyResolverTest {
    private final MergeKeyResolver resolver = new MergeKeyResolver();

    @Test
    void shouldResolveStrongKeyFromGtin() {
        DiscoverRecord record = new DiscoverRecord();
        CodeSignal codeSignal = new CodeSignal();
        codeSignal.setType("GTIN");
        codeSignal.setValue("4006381333931");
        record.getCodes().add(codeSignal);

        MergeKeyResolver.MergeKey key = resolver.resolve(record);
        Assertions.assertTrue(key.key().startsWith("S:GTIN:4006381333931"));
        Assertions.assertEquals("strong_gtin", key.reason());
    }

    @Test
    void shouldBeDeterministic() {
        DiscoverRecord record = new DiscoverRecord();
        record.setTitle("Pastilha Bosch");
        record.getVehicleBrands().add("VW");
        MergeKeyResolver.MergeKey first = resolver.resolve(record);
        MergeKeyResolver.MergeKey second = resolver.resolve(record);
        Assertions.assertEquals(first.key(), second.key());
        Assertions.assertEquals(first.reason(), second.reason());
    }
}
