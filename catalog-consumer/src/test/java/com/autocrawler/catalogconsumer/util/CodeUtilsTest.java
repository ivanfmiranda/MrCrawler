package com.autocrawler.catalogconsumer.util;

import com.autocrawler.catalogconsumer.domain.enums.CodeType;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class CodeUtilsTest {
    @Test
    void shouldValidateGtinChecksum() {
        Assertions.assertTrue(CodeUtils.isValidGtin("4006381333931"));
        Assertions.assertFalse(CodeUtils.isValidGtin("4006381333932"));
    }

    @Test
    void shouldNormalizeCodes() {
        Assertions.assertEquals("A2058850123", CodeUtils.normalizeCodeValue(CodeType.OEM, "A205 885 01 23"));
        Assertions.assertEquals("7891234567895", CodeUtils.normalizeCodeValue(CodeType.GTIN, "789.12345.67895"));
    }

    @Test
    void shouldMarkUsefulCodes() {
        Assertions.assertTrue(CodeUtils.isUseful(CodeType.MPN, "GP12345", "COFAP"));
        Assertions.assertFalse(CodeUtils.isUseful(CodeType.OTHER, "1234", ""));
    }
}
