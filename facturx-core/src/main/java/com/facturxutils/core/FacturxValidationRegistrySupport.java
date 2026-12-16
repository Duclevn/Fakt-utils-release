package com.facturxutils.core;

import com.facturxutils.core.internal.VesRegistries;
import com.helger.diver.api.coord.DVRCoordinate;
import com.helger.phive.api.executor.IValidationExecutor;
import com.helger.phive.api.executorset.IValidationExecutorSet;
import com.helger.phive.api.executorset.ValidationExecutorSetRegistry;
import com.helger.phive.france.FranceCTCValidation;
import com.helger.phive.xml.source.IValidationSourceXML;
import com.helger.phive.zugferd.ZugferdValidation;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

final class FacturxValidationRegistrySupport {

    private static final class VesRegistryHolder {
        private static final ValidationExecutorSetRegistry<IValidationSourceXML> INSTANCE =
            VesRegistries.create();
    }

    /** VESID lookups that do not validate read the build-generated catalog instead of the registry. */
    private static final class VesCatalogHolder {
        private static final Optional<Map<String, List<VesRegistries.CatalogEntry>>> INSTANCE =
            VesRegistries.readCatalog();
    }

    static ValidationExecutorSetRegistry<IValidationSourceXML> vesRegistry() {
        return VesRegistryHolder.INSTANCE;
    }

    static final String FRANCE_CTC_GROUP = FranceCTCValidation.GROUP_ID;

    static IValidationExecutorSet<IValidationSourceXML> latestVesSet(String groupId, String artifactId) {
        if (safe(groupId).isBlank() || safe(artifactId).isBlank()) {
            return null;
        }
        // The newest version in force today: a release registered ahead of its start date
        // (ZUGFeRD 2.6 / Factur-X 1.10 before 2027-01-04) becomes the default on that day.
        return VesRegistries.inForce(VesRegistries.versions(vesRegistry(), groupId, artifactId),
            VesRegistries.referenceDate());
    }

    static String latestVesId(String groupId, String artifactId) {
        if (safe(groupId).isBlank() || safe(artifactId).isBlank()) {
            return "";
        }
        Optional<Map<String, List<VesRegistries.CatalogEntry>>> catalog = VesCatalogHolder.INSTANCE;
        if (catalog.isPresent()) {
            return VesRegistries.inForceVesId(
                catalog.get().getOrDefault(VesRegistries.catalogKey(groupId, artifactId), List.of()),
                VesRegistries.referenceDate());
        }
        IValidationExecutorSet<IValidationSourceXML> vesSet = latestVesSet(groupId, artifactId);
        return vesSet == null ? "" : vesSet.getID().getAsSingleID();
    }

    static IValidationExecutorSet<IValidationSourceXML> latestFranceCtcVesSet(String artifactId) {
        return latestVesSet(FRANCE_CTC_GROUP, artifactId);
    }

    static IValidationExecutorSet<IValidationSourceXML> findVesSet(String vesId) {
        DVRCoordinate coordinate = DVRCoordinate.parseOrNull(vesId);
        if (coordinate == null) {
            return null;
        }
        IValidationExecutorSet<IValidationSourceXML> vesSet = vesRegistry().getOfID(coordinate);
        if (vesSet != null) {
            return vesSet;
        }
        DVRCoordinate aliased = aliasPseudoVersion(coordinate);
        if (aliased != null) {
            vesSet = vesRegistry().getOfID(aliased);
            if (vesSet != null) {
                return vesSet;
            }
        }
        DVRCoordinate mapped = ZugferdValidation.getMappedFacturXVESID(coordinate);
        return mapped == null ? null : vesRegistry().getOfID(mapped);
    }

    private static DVRCoordinate aliasPseudoVersion(DVRCoordinate coordinate) {
        if (!"eu.cen.en16931".equals(coordinate.getGroupID())) {
            return null;
        }
        String version = coordinate.getVersionString();
        if (!"latest".equals(version) && !"latest-active".equals(version)) {
            return null;
        }
        // The newest version in force, chosen as for every other rule set.
        String latest = latestVesId(coordinate.getGroupID(), coordinate.getArtifactID());
        return latest.isBlank() ? null : DVRCoordinate.parseOrNull(latest);
    }


    /**
     * Every registered version of a rule set whose rule files this build carries, newest first,
     * by version order. The desktop build drops the files of superseded versions that validation
     * never selects by itself (see the shade excludes in facturx-desktop/pom.xml), so those are
     * left out there.
     */
    static List<IValidationExecutorSet<IValidationSourceXML>> versionsOf(String groupId, String artifactId) {
        List<IValidationExecutorSet<IValidationSourceXML>> versions = new ArrayList<>(vesRegistry().findAll(
            vesSet -> vesSet.getID().getGroupID().equals(groupId)
                && vesSet.getID().getArtifactID().equals(artifactId)
                && rulesPackaged(vesSet)));
        versions.sort(Comparator.comparing(
            (IValidationExecutorSet<IValidationSourceXML> vesSet) -> vesSet.getID().getVersionObj()).reversed());
        return versions;
    }

    private static boolean rulesPackaged(IValidationExecutorSet<IValidationSourceXML> vesSet) {
        for (IValidationExecutor<IValidationSourceXML> executor : vesSet.getAllExecutors()) {
            if (!executor.getValidationArtefact().getRuleResource().exists()) {
                return false;
            }
        }
        return true;
    }

    static String latestFranceCtcVesId(String artifactId) {
        return latestVesId(FRANCE_CTC_GROUP, artifactId);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
