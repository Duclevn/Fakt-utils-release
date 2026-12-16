package com.facturxutils.desktop.worker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.facturxutils.core.RuleSetVersions;

import com.facturxutils.core.Severity;
import com.facturxutils.core.ValidationIssueDetails;
import com.facturxutils.core.ValidationLayer;
import com.facturxutils.core.ValidationReport;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * The equivalence gate is only as strong as its fingerprint: every field the
 * desktop shows must change it.
 */
class NativeWorkerFingerprintTest {
    private static final Map<String, String> BASE = Map.of(
        "sourceLocation", "/Invoice/cbc:ID",
        "test", "exists(cbc:ID)",
        "role", "fatal",
        "guidance", "Add the invoice number.");

    @Test
    void identicalResultsHaveTheSameFingerprint() {
        assertEquals(NativeWorkerScenarios.fingerprint(result(BASE)),
            NativeWorkerScenarios.fingerprint(result(BASE)));
    }

    @Test
    void everyFindingDetailChangesTheFingerprint() {
        String expected = NativeWorkerScenarios.fingerprint(result(BASE));
        for (String field : BASE.keySet()) {
            Map<String, String> changed = new HashMap<>(BASE);
            changed.put(field, BASE.get(field) + "-changed");
            assertNotEquals(expected, NativeWorkerScenarios.fingerprint(result(changed)),
                field + " is not part of the fingerprint");
        }
    }

    @Test
    void theNativeWorkerMayRegisterFewerRuleSetVersions() {
        String jvm = NativeWorkerScenarios.fingerprint(versions("1.3.17", "1.3.17", "1.3.14", "1.3.13"));
        assertNull(NativeWorkerScenarios.difference(jvm, jvm));
        assertNull(NativeWorkerScenarios.difference(jvm,
            NativeWorkerScenarios.fingerprint(versions("1.3.17", "1.3.17", "1.3.13"))));
    }

    @Test
    void registeredVersionsTheJvmLacksOrAnotherNewestVersionDiffer() {
        String jvm = NativeWorkerScenarios.fingerprint(versions("1.3.17", "1.3.17", "1.3.14", "1.3.13"));
        assertNotNull(NativeWorkerScenarios.difference(jvm,
            NativeWorkerScenarios.fingerprint(versions("1.3.17", "1.3.17", "1.3.15"))));
        assertNotNull(NativeWorkerScenarios.difference(jvm,
            NativeWorkerScenarios.fingerprint(versions("1.3.14", "1.3.14", "1.3.13"))));
        assertNotNull(NativeWorkerScenarios.difference(jvm,
            NativeWorkerScenarios.fingerprint(versions("1.3.17", "1.3.17", "1.3.13", "1.3.14"))));
        assertNotNull(NativeWorkerScenarios.difference(jvm,
            NativeWorkerScenarios.fingerprint(versions("1.3.14", "1.3.17", "1.3.14", "1.3.13"))));
    }

    private static WorkerResult versions(String used, String... registered) {
        StringBuilder message = new StringBuilder("Validated with EN 16931 CII ").append(used)
            .append(" (eu.cen.en16931:cii:").append(used).append("). Registered versions, newest first: ");
        for (int index = 0; index < registered.length; index++) {
            message.append(index > 0 ? "; " : "").append(registered[index])
                .append(" = EN 16931 CII ").append(registered[index]);
        }
        ValidationReport report = new ValidationReport();
        report.add(Severity.INFO, ValidationLayer.PHIVE, RuleSetVersions.CODE, message.append('.').toString(),
            "invoice.xml", "eu.cen.en16931:cii:" + used);
        return new WorkerResult("request", WorkerStatus.SUCCESS, report, List.of(), "", "");
    }

    private static WorkerResult result(Map<String, String> fields) {
        ValidationReport report = new ValidationReport();
        report.add(Severity.ERROR, ValidationLayer.PHIVE, "BR-02", "An Invoice shall have an Invoice number.",
            "/Invoice", "artefact",
            new ValidationIssueDetails(fields.get("sourceLocation"), fields.get("test"), fields.get("role")),
            fields.get("guidance"));
        WorkerOutput output = new WorkerOutput("invoice.xml", "xml",
            "<Invoice/>".getBytes(StandardCharsets.UTF_8), report);
        return new WorkerResult("request", WorkerStatus.SUCCESS, report, List.of(output), "", "");
    }
}
