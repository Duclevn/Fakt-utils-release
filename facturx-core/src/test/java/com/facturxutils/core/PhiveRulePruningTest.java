package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.core.internal.VesRegistries;
import com.helger.phive.api.executor.IValidationExecutor;
import com.helger.phive.api.executorset.IValidationExecutorSet;
import com.helger.phive.api.executorset.ValidationExecutorSetRegistry;
import com.helger.phive.peppol.pint.PeppolValidationPint;
import com.helger.phive.xml.source.IValidationSourceXML;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Guards the shade excludes in facturx-desktop/pom.xml that drop superseded phive rule versions
 * from the desktop JAR. Unit tests run on the unshaded class path, so a wrong exclude would only
 * surface in the packaged application; this test fails first.
 */
class PhiveRulePruningTest {
    private static final String PHIVE_RULES_FILTER = "com.helger.phive.rules:*";
    private static final Pattern REFERENCE =
        Pattern.compile("(?:schemaLocation|href)\\s*=\\s*\"([^\"#]+)\"");

    @Test
    void excludesNoResourceOfASelectableRuleSet() throws Exception {
        List<String> excludes = desktopPhiveExcludes();
        Set<String> selectable = new TreeSet<>();
        Set<String> superseded = new TreeSet<>();
        collectResources(selectable, superseded);
        superseded.removeAll(selectable);

        List<String> excludedButSelectable = selectable.stream()
            .filter(resource -> excludes.stream().anyMatch(pattern -> matches(pattern, resource)))
            .toList();
        assertEquals(List.of(), excludedButSelectable,
            "facturx-desktop/pom.xml excludes resources that validation can still select");

        List<String> stalePatterns = excludes.stream()
            .filter(pattern -> superseded.stream().noneMatch(resource -> matches(pattern, resource)))
            .toList();
        assertEquals(List.of(), stalePatterns,
            "facturx-desktop/pom.xml excludes paths that no superseded rule set uses");
    }

    @Test
    void keepsTheRuleSetsThatValidationResolves() {
        assertFalse(FacturxValidationRegistrySupport.latestVesId("eu.cen.en16931", "cii").isBlank());
        assertTrue(isSelectable(FacturxValidationRegistrySupport.findVesSet("eu.cen.en16931:cii:latest")));
        assertTrue(isSelectable(FacturxValidationRegistrySupport.findVesSet("de.xrechnung:cii:2.0.1")));
    }

    @Test
    void theEn16931LatestAliasIsTheNewestRegisteredVersion() {
        for (String syntax : List.of("cii", "ubl")) {
            String newest = FacturxValidationRegistrySupport.latestVesId("eu.cen.en16931", syntax);
            assertFalse(newest.isBlank(), syntax);
            for (String alias : List.of("latest", "latest-active")) {
                IValidationExecutorSet<IValidationSourceXML> resolved =
                    FacturxValidationRegistrySupport.findVesSet("eu.cen.en16931:" + syntax + ":" + alias);
                assertEquals(newest, resolved == null ? null : resolved.getID().getAsSingleID(), syntax + " " + alias);
            }
        }
    }

    /**
     * Mirrors how validation picks rule sets: the latest version of each artifact, every
     * non-deprecated set (Peppol latest-active, for example), and all XRechnung and Peppol
     * versions, because DDD can name those versions explicitly. Of a national rule set: the versions
     * it offers today.
     */
    private static boolean isSelectable(IValidationExecutorSet<IValidationSourceXML> vesSet) {
        if (vesSet == null) {
            return false;
        }
        String groupId = vesSet.getID().getGroupID();
        if (VesRegistries.isNational(groupId)) {
            return VesRegistries.offered(VesRegistries.versions(FacturxValidationRegistrySupport.vesRegistry(),
                    groupId, vesSet.getID().getArtifactID()), VesRegistries.referenceDate()).stream()
                .anyMatch(offered -> offered.getID().equals(vesSet.getID()));
        }
        if (FacturxValidationRegistrySupport.vesRegistry().getOfID(vesSet.getID()) == null) {
            return false;
        }
        IValidationExecutorSet<IValidationSourceXML> latest = FacturxValidationRegistrySupport
            .latestVesSet(groupId, vesSet.getID().getArtifactID());
        return !vesSet.getStatus().isDeprecated()
            || vesSet.getID().equals(latest.getID())
            || groupId.startsWith("de.xrechnung")
            || groupId.startsWith("eu.peppol")
            || groupId.startsWith("org.peppol");
    }

    private static void collectResources(Set<String> selectable, Set<String> superseded) throws IOException {
        List<IValidationExecutorSet<IValidationSourceXML>> packaged =
            new ArrayList<>(VesRegistries.createUnfiltered().getAll());
        // The PINT module also holds the rules of countries the app does not register.
        ValidationExecutorSetRegistry<IValidationSourceXML> pint = new ValidationExecutorSetRegistry<>();
        PeppolValidationPint.initPeppolPint(pint);
        packaged.addAll(pint.getAll());
        for (IValidationExecutorSet<IValidationSourceXML> vesSet : packaged) {
            Set<String> target = isSelectable(vesSet) ? selectable : superseded;
            for (IValidationExecutor<IValidationSourceXML> executor : vesSet.getAllExecutors()) {
                collectClosure(executor.getValidationArtefact().getRuleResource().getPath(), target);
            }
        }
    }

    /** Adds a rule resource and every relative XSD/XSLT include or import it pulls in. */
    private static void collectClosure(String path, Set<String> target) throws IOException {
        String resource = path.startsWith("/") ? path.substring(1) : path;
        if (!target.add(resource) || !(resource.endsWith(".xsd") || resource.endsWith(".xsl")
            || resource.endsWith(".xslt"))) {
            return;
        }
        String text;
        try (InputStream input = PhiveRulePruningTest.class.getClassLoader().getResourceAsStream(resource)) {
            if (input == null) {
                return;
            }
            text = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        String directory = resource.substring(0, resource.lastIndexOf('/') + 1);
        Matcher matcher = REFERENCE.matcher(text);
        while (matcher.find()) {
            String reference = matcher.group(1);
            if (!reference.contains(":")) {
                collectClosure(Path.of(directory + reference).normalize().toString().replace('\\', '/'), target);
            }
        }
    }

    private static List<String> desktopPhiveExcludes() throws Exception {
        Path pom = Path.of("..", "facturx-desktop", "pom.xml");
        assertTrue(Files.isRegularFile(pom), "Run from the facturx-core module directory: " + pom.toAbsolutePath());
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        Document document = factory.newDocumentBuilder().parse(pom.toFile());
        NodeList filters = document.getElementsByTagName("filter");
        List<String> excludes = new ArrayList<>();
        for (int i = 0; i < filters.getLength(); i++) {
            Element filter = (Element) filters.item(i);
            if (PHIVE_RULES_FILTER.equals(text(filter, "artifact"))) {
                NodeList entries = filter.getElementsByTagName("exclude");
                for (int j = 0; j < entries.getLength(); j++) {
                    excludes.add(entries.item(j).getTextContent().trim());
                }
            }
        }
        assertFalse(excludes.isEmpty(), "No " + PHIVE_RULES_FILTER + " shade excludes found in " + pom);
        return excludes;
    }

    private static String text(Element parent, String name) {
        NodeList nodes = parent.getElementsByTagName(name);
        return nodes.getLength() == 0 ? "" : nodes.item(0).getTextContent().trim();
    }

    /** Ant-style matching as used by maven-shade-plugin: ** spans directories, * and ? stay within one. */
    private static boolean matches(String pattern, String resource) {
        return resource.matches(toRegex(pattern));
    }

    private static String toRegex(String pattern) {
        StringBuilder regex = new StringBuilder();
        for (int i = 0; i < pattern.length(); i++) {
            char current = pattern.charAt(i);
            if (current == '*' && i + 1 < pattern.length() && pattern.charAt(i + 1) == '*') {
                regex.append(".*");
                i++;
            } else if (current == '?') {
                regex.append("[^/]");
            } else if (current == '*') {
                regex.append("[^/]*");
            } else {
                regex.append(Pattern.quote(String.valueOf(current)));
            }
        }
        return regex.toString();
    }
}
