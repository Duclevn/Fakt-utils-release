package com.facturxutils.core.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.helger.phive.api.executorset.IValidationExecutorSet;
import com.helger.phive.api.executorset.ValidationExecutorSetRegistry;
import com.helger.phive.xml.source.IValidationSourceXML;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VesRegistriesTest {
    private static final LocalDate ZUGFERD_2_6_START = LocalDate.of(2027, 1, 4);

    @TempDir
    Path temporaryDirectory;

    @Test
    void generatedCatalogChoosesWhatTheRegistryChoosesOnEveryDay() {
        ValidationExecutorSetRegistry<IValidationSourceXML> registry = VesRegistries.create();
        Map<String, List<VesRegistries.CatalogEntry>> catalog = VesRegistries.readCatalog().orElseThrow(
            () -> new AssertionError("the build must generate " + VesRegistries.CATALOG_RESOURCE));

        for (LocalDate day : List.of(LocalDate.now(), ZUGFERD_2_6_START.minusDays(1), ZUGFERD_2_6_START,
            LocalDate.of(2099, 1, 1))) {
            registry.getAll().forEach(vesSet -> {
                String group = vesSet.getID().getGroupID();
                String artifact = vesSet.getID().getArtifactID();
                List<VesRegistries.CatalogEntry> entries = catalog.get(VesRegistries.catalogKey(group, artifact));
                assertNotNull(entries, group + ":" + artifact);
                assertEquals(
                    VesRegistries.inForce(VesRegistries.versions(registry, group, artifact), day).getID().getAsSingleID(),
                    VesRegistries.inForceVesId(entries, day), group + ":" + artifact + " on " + day);
            });
        }
    }

    @Test
    void zugferd26IsTheDefaultOnlyFromItsStartDate() {
        ValidationExecutorSetRegistry<IValidationSourceXML> registry = VesRegistries.create();
        for (String group : List.of("de.zugferd", "fr.factur-x")) {
            List<IValidationExecutorSet<IValidationSourceXML>> versions =
                VesRegistries.versions(registry, group, "en16931");
            IValidationExecutorSet<IValidationSourceXML> newest = versions.getFirst();
            assertEquals(ZUGFERD_2_6_START, VesRegistries.validFrom(newest), group);
            assertFalse(VesRegistries.inForce(versions, ZUGFERD_2_6_START.minusDays(1)) == newest, group);
            assertTrue(VesRegistries.inForce(versions, ZUGFERD_2_6_START) == newest, group);
        }
    }

    @Test
    void referenceDateFollowsTheTestProperty() {
        String before = System.getProperty(VesRegistries.REFERENCE_DATE_PROPERTY);
        try {
            System.setProperty(VesRegistries.REFERENCE_DATE_PROPERTY, "2027-01-04");
            assertEquals(ZUGFERD_2_6_START, VesRegistries.referenceDate());
            System.setProperty(VesRegistries.REFERENCE_DATE_PROPERTY, "not a date");
            assertEquals(LocalDate.now(), VesRegistries.referenceDate());
        } finally {
            if (before == null) {
                System.clearProperty(VesRegistries.REFERENCE_DATE_PROPERTY);
            } else {
                System.setProperty(VesRegistries.REFERENCE_DATE_PROPERTY, before);
            }
        }
    }

    @Test
    void mainWritesARoundTrippableCatalog() throws Exception {
        Path output = temporaryDirectory.resolve("nested").resolve("catalog.tsv");

        VesRegistries.main(new String[] {output.toString()});

        String text = Files.readString(output, StandardCharsets.UTF_8);
        assertTrue(text.startsWith("# Generated"));
        SortedMap<String, List<VesRegistries.CatalogEntry>> expected =
            VesRegistries.catalogEntries(VesRegistries.create(), LocalDate.now());
        assertFalse(expected.isEmpty());
        assertEquals(expected.values().stream().mapToLong(List::size).sum(),
            text.lines().filter(line -> !line.startsWith("#")).count());
        expected.forEach((key, entries) -> entries.forEach(entry -> assertTrue(text.contains(key + "\t"
            + entry.vesId() + "\t" + (entry.validFrom() == null ? "" : entry.validFrom()) + "\n"), key)));
    }
}
