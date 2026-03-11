package com.autocrawler.catalogconsumer.ingest;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class DiscoverRecordParserTest {
    private final DiscoverRecordParser parser = new DiscoverRecordParser(new ObjectMapper());

    @Test
    void shouldParseSignalsAndDimensions() {
        String line = "{\"id\":\"rec-1\",\"url\":\"https://x\",\"title\":\"Pastilha\",\"qualityScore\":0.8,"
                + "\"signals\":{\"vehicleBrands\":[\"VW\"],\"partNumbersDetected\":[\"0986AF1234\"],"
                + "\"codes\":[{\"type\":\"MPN\",\"value\":\"0986AF1234\",\"brand\":\"BOSCH\"}],"
                + "\"dimensions\":{\"lengthMm\":120,\"widthMm\":45,\"heightMm\":35,\"weightG\":520}}}";
        DiscoverRecord record = parser.parseLine(line);
        Assertions.assertNotNull(record);
        Assertions.assertEquals("rec-1", record.getSourceRecordId());
        Assertions.assertEquals("VW", record.getVehicleBrands().get(0));
        Assertions.assertEquals("0986AF1234", record.getPartNumbersDetected().get(0));
        Assertions.assertEquals(1, record.getCodes().size());
        Assertions.assertNotNull(record.getDimensions());
        Assertions.assertTrue(record.getDimensions().isComplete());
    }
}
