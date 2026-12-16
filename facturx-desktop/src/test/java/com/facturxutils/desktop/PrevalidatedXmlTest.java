package com.facturxutils.desktop;

import com.facturxutils.core.ValidationReport;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrevalidatedXmlTest {
    @Test
    void reusesTheReportOnlyForTheExactBytesItDescribes() {
        byte[] validated = "<Invoice>1</Invoice>".getBytes(StandardCharsets.UTF_8);
        ValidationReport report = new ValidationReport();
        ValidationReport revalidated = new ValidationReport();
        List<String> fallbackCalls = new ArrayList<>();
        PrevalidatedXml prevalidated = new PrevalidatedXml(validated, report, (xml, systemId) -> {
            fallbackCalls.add(new String(xml, StandardCharsets.UTF_8) + "@" + systemId);
            return revalidated;
        });
        // Changing the caller's array later must not make other content match.
        validated[9] = '2';

        assertSame(report, prevalidated.validate(
            "<Invoice>1</Invoice>".getBytes(StandardCharsets.UTF_8), "copy.xml"));
        assertTrue(fallbackCalls.isEmpty());

        assertSame(revalidated, prevalidated.validate(validated, "copy.xml"));
        assertEquals(List.of("<Invoice>2</Invoice>@copy.xml"), fallbackCalls);
    }
}
