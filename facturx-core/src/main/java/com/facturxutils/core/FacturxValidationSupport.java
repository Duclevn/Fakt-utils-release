package com.facturxutils.core;

import com.facturxutils.core.internal.XmlSupport;
import com.helger.diagnostics.error.IError;
import com.helger.phive.api.execute.ValidationExecutionManager;
import com.helger.phive.api.executor.IValidationExecutor;
import com.helger.phive.api.executorset.IValidationExecutorSet;
import com.helger.phive.api.result.ValidationResult;
import com.helger.phive.api.result.ValidationResultList;
import com.helger.phive.xml.source.IValidationSourceXML;
import com.helger.phive.xml.source.ValidationSourceXML;
import com.helger.schematron.svrl.SVRLResourceError;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.w3c.dom.Document;

final class FacturxValidationSupport {

    private static void requireXmlWithinLimit(byte[] xml) {
        FacturxService.requireXmlWithinLimit(xml);
    }

    private static boolean isPdf(Path path) {
        String name = path.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot >= 0 && name.substring(dot + 1).equalsIgnoreCase("pdf");
    }
    static ValidationReport validatePdf(Path pdf) {
        return validatePdf(pdf, ValidationProfile.DEFAULT);
    }

    static ValidationReport validatePdf(Path pdf, ValidationProfile profile) {
        return validatePdf(pdf, profile, "");
    }

    static ValidationReport validatePdf(Path pdf, ValidationProfile profile, String ruleSetVersion) {
        return validatePdf(pdf, profile, ruleSetVersion, null, null);
    }

    /**
     * As above, for a caller that has already inspected the PDF and extracted its XML (opening an
     * invoice does both): a non-null {@code knownInspection} or {@code knownXml} is used instead of
     * reading the file for it again. The caller must have read them from this same file.
     */
    static ValidationReport validatePdf(Path pdf, ValidationProfile profile, String ruleSetVersion,
        FacturxService.PdfInspection knownInspection, byte[] knownXml) {
        ValidationReport report = new ValidationReport();
        ValidationProfile validationProfile = profile == null ? ValidationProfile.DEFAULT : profile;
        boolean inspectionSucceeded = false;
        FacturxService.PdfInspection inspection = knownInspection;
        try {
            if (inspection == null) {
                FacturxService.requireSourceFileWithinLimit(pdf.toAbsolutePath());
                inspection = FacturxPdfInspectionSupport.inspectPdf(pdf);
            }
            inspectionSucceeded = true;
        } catch (FacturxException e) {
            report.add(Severity.FATAL, ValidationLayer.KALTBLUT, "PDF-XML", e.getMessage(), pdf.toString());
        } catch (Exception e) {
            report.add(Severity.FATAL, ValidationLayer.KALTBLUT, "KALTBLUT-ERROR",
                "Could not validate PDF with Kaltblut: " + e.getMessage(), pdf.toString());
        }

        // XML extraction/validation and the independent Kaltblut container/PDF-A
        // checks must not share a failure boundary. A malformed attachment or
        // missing XML should still report PDF/container findings.
        if (inspectionSucceeded && inspection != null) {
            try {
                byte[] xml = knownXml != null ? knownXml : FacturxPdfInspectionSupport.extractPrimaryXml(pdf);
                report.addAll(validateXml(xml, pdf.getFileName().toString(), validationProfile,
                    inspection.hybridIdentity(), ruleSetVersion));
            } catch (FacturxException e) {
                report.add(Severity.FATAL, ValidationLayer.KALTBLUT, "PDF-XML", e.getMessage(), pdf.toString());
            } catch (Exception e) {
                report.add(Severity.FATAL, ValidationLayer.KALTBLUT, "KALTBLUT-ERROR",
                    "Could not validate embedded XML: " + e.getMessage(), pdf.toString());
            }
        }

        if (inspectionSucceeded) {
            try {
                report.addAll(KaltblutHybridSupport.validate(pdf));
            } catch (FacturxException e) {
                report.add(Severity.FATAL, ValidationLayer.KALTBLUT, "KALTBLUT-ERROR",
                    e.getMessage(), pdf.toString());
            } catch (Exception e) {
                report.add(Severity.FATAL, ValidationLayer.KALTBLUT, "KALTBLUT-ERROR",
                    "Could not validate PDF with Kaltblut: " + e.getMessage(), pdf.toString());
            }
        }
        addOkIfEmpty(report);
        return report;
    }

    static ValidationReport validateXml(byte[] xml, String systemId) {
        return validateXml(xml, systemId, ValidationProfile.DEFAULT);
    }

    static ValidationReport validateXmlWithFacturxFormat(byte[] xml, String systemId, ValidationProfile profile) {
        return validateXmlWithFacturxFormat(xml, systemId, null, profile);
    }

    static ValidationReport validateXmlWithFacturxFormat(
        byte[] xml,
        String systemId,
        Path sourcePdf,
        ValidationProfile profile) {
        return validateXmlWithFacturxFormat(xml, systemId, sourcePdf, profile, "");
    }

    static ValidationReport validateXmlWithFacturxFormat(
        byte[] xml,
        String systemId,
        Path sourcePdf,
        ValidationProfile profile,
        String ruleSetVersion) {

        ValidationProfile validationProfile = profile == null ? ValidationProfile.DEFAULT : profile;
        FacturxService.PdfHybridIdentity hybridIdentity = sourcePdf != null && isPdf(sourcePdf)
            ? FacturxPdfInspectionSupport.detectPdfHybridIdentity(sourcePdf)
            : FacturxService.PdfHybridIdentity.NONE;
        ValidationReport report = validateXml(xml, systemId, validationProfile, hybridIdentity, ruleSetVersion);
        addOkIfEmpty(report);
        return report;
    }

    static ValidationReport validateXml(byte[] xml, String systemId, ValidationProfile profile) {
        return validateXml(xml, systemId, profile, "");
    }

    static ValidationReport validateXml(byte[] xml, String systemId, ValidationProfile profile, String ruleSetVersion) {
        return validateXml(xml, systemId, profile, FacturxService.PdfHybridIdentity.NONE, ruleSetVersion);
    }

    /**
     * {@code ruleSetVersion}, when not blank, is a version of the detected rule set to run instead
     * of its default one. Under the Default profile it is a version of the detected rule set (Flux 1 and
     * Flux 10 run one rule set under either profile); under France CTC it is a release of the France CTC
     * rule set, while the first layer keeps its default version.
     */
    private static ValidationReport validateXml(
        byte[] xml,
        String systemId,
        ValidationProfile profile,
        FacturxService.PdfHybridIdentity hybridIdentity,
        String ruleSetVersion) {

        ValidationProfile validationProfile = profile == null ? ValidationProfile.DEFAULT : profile;
        try {
            requireXmlWithinLimit(xml);
        } catch (FacturxException e) {
            ValidationReport report = new ValidationReport();
            report.add(Severity.FATAL, ValidationLayer.XML, "XML-LIMIT", e.getMessage(), systemId);
            return report;
        }
        ValidationReport report = new ValidationReport();
        Document document;
        try {
            document = XmlSupport.parse(xml);
        } catch (FacturxException e) {
            report.add(Severity.FATAL, ValidationLayer.XML, "XML-MALFORMED", e.getMessage(), systemId);
            return report;
        }

        FacturxService.DocumentIdentity identity = FacturxDocumentIdentitySupport.documentIdentity(document, hybridIdentity);
        FacturxDocumentIdentitySupport.addDddProfileInfo(report, identity, systemId);

        NationalFormat format = NationalFormat.of(document);
        if (format != null) {
            addNationalFormatValidation(report, document, xml, format, identity, ruleSetVersion, systemId);
            return report;
        }

        // DDD does not identify the France PPF Flux 1 or Flux 10 formats. They are
        // nevertheless ordinary phive rule sets, so route them before the composite
        // France CTC path for both the default and France CTC profile selections.
        if (FacturxDocumentIdentitySupport.isFranceFluxVesId(identity.vesId())) {
            IValidationExecutorSet<IValidationSourceXML> fluxVesSet = FacturxValidationRegistrySupport.findVesSet(identity.vesId());
            if (fluxVesSet == null) {
                report.add(Severity.FATAL, ValidationLayer.PHIVE, "VESID-NOT-REGISTERED",
                    "No phive rule set is registered for VESID " + identity.vesId() + ".", systemId);
                return report;
            }
            fluxVesSet = chooseRuleSetVersion(report, fluxVesSet, ruleSetVersion, systemId);
            if (fluxVesSet == null) {
                return report;
            }
            addPhiveValidation(report, document, systemId, fluxVesSet, ValidationLayer.PHIVE, false, false);
            addOkIfEmpty(report);
            return report;
        }

        if (validationProfile == ValidationProfile.FRANCE_CTC) {
            addFranceCtcPhiveValidation(report, document, identity, systemId, ruleSetVersion);
            addOkIfEmpty(report);
            return report;
        }

        IValidationExecutorSet<IValidationSourceXML> vesSet = identity.vesId().isBlank()
            ? null : FacturxValidationRegistrySupport.findVesSet(identity.vesId());
        if (vesSet == null) {
            vesSet = en16931BaseVesSet(report, document, systemId);
        }
        if (vesSet == null && identity.vesId().isBlank()) {
            report.add(Severity.FATAL, ValidationLayer.DDD, "VESID-NOT-DETERMINED",
                "DDD could not determine a VESID for this XML payload.", systemId);
            return report;
        }
        if (vesSet == null) {
            report.add(Severity.FATAL, ValidationLayer.PHIVE, "VESID-NOT-REGISTERED",
                "No phive rule set is registered for VESID " + identity.vesId() + ".", systemId);
            return report;
        }

        vesSet = chooseRuleSetVersion(report, vesSet, ruleSetVersion, systemId);
        if (vesSet == null) {
            return report;
        }
        addPhiveValidation(report, document, systemId, vesSet, ValidationLayer.PHIVE, false, false);

        addOkIfEmpty(report);
        return report;
    }

    /**
     * A format that is neither CII nor UBL has one rule set, its schema, under either profile. What the country's
     * portal checks beyond it follows when the schema is met.
     */
    private static void addNationalFormatValidation(ValidationReport report, Document document, byte[] xml,
        NationalFormat format, FacturxService.DocumentIdentity identity, String ruleSetVersion, String systemId) {

        IValidationExecutorSet<IValidationSourceXML> vesSet = identity.vesId().isEmpty()
            ? null : FacturxValidationRegistrySupport.findVesSet(identity.vesId());
        if (vesSet == null) {
            NationalFormat.Finding unsupported = format.unsupported(identity.profileName());
            report.add(Severity.FATAL, ValidationLayer.PHIVE, unsupported.code(), unsupported.message(), systemId);
            return;
        }
        // Without releases the document names its one version: the others are not a choice for it.
        vesSet = format.hasSchemaReleases() ? chooseRuleSetVersion(report, vesSet, ruleSetVersion, systemId)
            : chooseRuleSetVersion(report, vesSet, List.of(vesSet), "", systemId);
        if (vesSet == null) {
            return;
        }
        if (addPhiveValidation(report, document, systemId, vesSet, ValidationLayer.PHIVE, false, false)) {
            report.add(Severity.INFO, format.layer(), ValidationIssue.RULES_NOT_RUN_CODE,
                "The business rules were not run because the XML does not match the schema."
                    + " Correct the XSD errors and validate again.", systemId);
            return;
        }
        format.addRules(report, document.getDocumentElement(), xml);
        NationalFormat.Finding scope = format.scope(identity.profileName());
        report.add(Severity.INFO, format.layer(), scope.code(), scope.message(), systemId);
    }

    /**
     * The EN 16931 rules for a national or sector specification that has no rule set here, or null. A warning says
     * that the specification's own rules were not checked, so a clean result cannot be taken for more than it is.
     */
    private static IValidationExecutorSet<IValidationSourceXML> en16931BaseVesSet(
        ValidationReport report, Document document, String systemId) {

        String specification = FacturxDocumentIdentitySupport.summarizeGuideline(document).strip();
        FacturxService.FacturxVesid base = FacturxDocumentIdentitySupport.en16931BaseVesid(document, specification);
        IValidationExecutorSet<IValidationSourceXML> vesSet =
            base == null ? null : FacturxValidationRegistrySupport.findVesSet(base.vesId());
        if (vesSet != null) {
            report.add(Severity.WARNING, ValidationLayer.PHIVE, ValidationIssue.BASE_RULES_ONLY_CODE,
                "Only the EN 16931 rules were checked. Fakt-utils has no rule set for " + specification, systemId);
        }
        return vesSet;
    }

    /**
     * The version of the detected rule set to run: the requested one, or the detected one when
     * none is requested. States the rule set and its registered versions in the report; a version
     * the rule set does not register is a fatal finding and null.
     */
    private static IValidationExecutorSet<IValidationSourceXML> chooseRuleSetVersion(
        ValidationReport report,
        IValidationExecutorSet<IValidationSourceXML> detected,
        String ruleSetVersion,
        String systemId) {

        return chooseRuleSetVersion(report, detected, FacturxValidationRegistrySupport.versionsOf(
            detected.getID().getGroupID(), detected.getID().getArtifactID()), ruleSetVersion, systemId);
    }

    /**
     * Like {@link #chooseRuleSetVersion(ValidationReport, IValidationExecutorSet, String, String)}, from the given
     * versions, newest first; they may belong to more than one artifact of the group (a Factur-X PDF under France
     * CTC runs an older release on its CII set), and the report then names the artifact of the chosen one.
     */
    private static IValidationExecutorSet<IValidationSourceXML> chooseRuleSetVersion(
        ValidationReport report,
        IValidationExecutorSet<IValidationSourceXML> detected,
        List<IValidationExecutorSet<IValidationSourceXML>> versions,
        String ruleSetVersion,
        String systemId) {

        String groupId = detected.getID().getGroupID();
        String ruleSet = groupId + ":" + detected.getID().getArtifactID();
        String wanted = safe(ruleSetVersion).strip();
        IValidationExecutorSet<IValidationSourceXML> chosen = detected;
        if (!wanted.isEmpty()) {
            chosen = versions.stream()
                .filter(vesSet -> wanted.equals(vesSet.getID().getVersionString()))
                .findFirst()
                .orElse(null);
            if (chosen == null) {
                report.add(Severity.FATAL, ValidationLayer.PHIVE, RuleSetVersions.UNAVAILABLE_CODE,
                    "Version " + wanted + " of rule set " + ruleSet + " is not registered. Registered versions, newest first: "
                        + String.join(", ", versions.stream().map(vesSet -> vesSet.getID().getVersionString()).toList())
                        + ".", systemId);
                return null;
            }
        }
        List<String> versionNames = versions.stream().map(vesSet -> vesSet.getID().getVersionString()).toList();
        if (!versionNames.isEmpty() && versionNames.contains(chosen.getID().getVersionString())) {
            List<String> displayNames = versions.stream().map(vesSet -> safe(vesSet.getDisplayName())).toList();
            new RuleSetVersions(groupId + ":" + chosen.getID().getArtifactID(), chosen.getID().getVersionString(),
                versionNames, displayNames, detected.getID().getVersionString()).addTo(report, systemId);
        }
        return chosen;
    }

    private static void addFranceCtcPhiveValidation(
        ValidationReport report,
        Document document,
        FacturxService.DocumentIdentity identity,
        String systemId,
        String ruleSetVersion) {

        String franceArtifactId = FacturxDocumentIdentitySupport.franceCtcArtifactId(document, identity);
        IValidationExecutorSet<IValidationSourceXML> franceVesSet = FacturxValidationRegistrySupport.latestFranceCtcVesSet(franceArtifactId);
        if (franceVesSet == null) {
            report.add(Severity.FATAL, ValidationLayer.FR_CTC, "FR-CTC-ROUTE-UNSUPPORTED",
                "Helger phive France CTC validation is not available for this XML profile.", systemId);
            return;
        }
        // The chosen version is one of the France CTC rule set; the first layer keeps its default version.
        // A Factur-X profile has its own France CTC set only from 1.4-04 on: an older release runs its CII set,
        // as a platform still on that release does with the XML of a Factur-X PDF.
        List<IValidationExecutorSet<IValidationSourceXML>> franceVersions = FacturxValidationRegistrySupport.versionsOf(
            FacturxValidationRegistrySupport.FRANCE_CTC_GROUP, franceArtifactId);
        String olderArtifactId = FacturxDocumentIdentitySupport.franceCtcOlderReleaseArtifactId(document, franceArtifactId);
        if (!olderArtifactId.isEmpty()) {
            franceVersions = withOlderReleases(franceVersions, FacturxValidationRegistrySupport.versionsOf(
                FacturxValidationRegistrySupport.FRANCE_CTC_GROUP, olderArtifactId));
        }
        franceVesSet = chooseRuleSetVersion(report, franceVesSet, franceVersions, ruleSetVersion, systemId);
        if (franceVesSet == null) {
            return;
        }

        IValidationExecutorSet<IValidationSourceXML> complianceVesSet = FacturxValidationRegistrySupport.findVesSet(identity.vesId());
        // DDD identity is intentionally not changed by this recovery. The
        // France CIUS inference is validation-scoped and is visible as its own
        // informational finding below.
        FacturxService.FacturxVesid franceCiusFallback = null;
        if (complianceVesSet == null) {
            franceCiusFallback = FacturxDocumentIdentitySupport.franceCtcCiusComplianceVesid(document, FacturxDocumentIdentitySupport.summarizeGuideline(document));
            if (franceCiusFallback != null) {
                complianceVesSet = FacturxValidationRegistrySupport.findVesSet(franceCiusFallback.vesId());
                if (complianceVesSet != null) {
                    report.add(
                        Severity.INFO,
                        ValidationLayer.PHIVE,
                        "COMPLIANCE-VESID-FALLBACK",
                        "France CIUS fallback selected compliance VESID " + franceCiusFallback.vesId() + ".",
                        systemId,
                        franceCiusFallback.vesId());
                }
            }
        }
        // A composite set (EXTENDED-CTC-FR, CDAR) is its own first layer. An older release that stands in for a
        // Factur-X set is not: today's Factur-X rules stay the first layer and only its French rules are kept, as
        // for every other older release (a Factur-X EXTENDED error must not vanish under 1.3.1).
        boolean olderStandIn = !franceVesSet.getID().getArtifactID().equals(franceArtifactId);
        if (!olderStandIn && FacturxDocumentIdentitySupport.isFranceCompositeProfile(franceVesSet.getID().getArtifactID())) {
            complianceVesSet = franceVesSet;
        }
        if (complianceVesSet == null) {
            report.add(Severity.FATAL, ValidationLayer.PHIVE, "COMPLIANCE-VESID-NOT-REGISTERED",
                identity.vesId().isBlank()
                    ? "No layer-1 compliance VESID could be determined for this XML profile."
                    : "No layer-1 phive rule set is registered for VESID " + identity.vesId() + ".",
                systemId);
            return;
        }

        String complianceVesId = complianceVesSet.getID().getAsSingleID();
        String franceVesId = franceVesSet.getID().getAsSingleID();
        report.add(Severity.INFO, ValidationLayer.PHIVE, "COMPLIANCE-VESID",
            complianceVesId, systemId, complianceVesId);
        report.add(Severity.INFO, ValidationLayer.FR_CTC, "FR-CTC-VESID",
            franceVesId, systemId, franceVesId);
        if (complianceVesSet.getID().equals(franceVesSet.getID())) {
            addPhiveValidation(report, document, systemId, franceVesSet, ValidationLayer.PHIVE, false, true);
        } else {
            boolean schemaErrorsReported = addPhiveValidation(
                report, document, systemId, complianceVesSet, ValidationLayer.PHIVE, false, false);
            // The France sets can use another schema than layer 1 (CII D22B beside D16B), and an error of
            // it keeps the France rules from running: it is dropped only when layer 1 has schema errors too.
            addPhiveValidation(report, document, systemId, franceVesSet, ValidationLayer.FR_CTC, true, false,
                !schemaErrorsReported);
        }
    }

    /** The versions, newest first, followed by those of {@code older} that are older than all of them. */
    private static List<IValidationExecutorSet<IValidationSourceXML>> withOlderReleases(
        List<IValidationExecutorSet<IValidationSourceXML>> versions,
        List<IValidationExecutorSet<IValidationSourceXML>> older) {

        if (versions.isEmpty()) {
            return versions;
        }
        var oldest = versions.getLast().getID().getVersionObj();
        List<IValidationExecutorSet<IValidationSourceXML>> all = new java.util.ArrayList<>(versions);
        older.stream().filter(vesSet -> vesSet.getID().getVersionObj().compareTo(oldest) < 0).forEach(all::add);
        return List.copyOf(all);
    }

    private static boolean addPhiveValidation(
        ValidationReport report,
        Document document,
        String systemId,
        IValidationExecutorSet<IValidationSourceXML> vesSet,
        ValidationLayer defaultLayer,
        boolean franceArtefactsOnly,
        boolean splitFranceArtefacts) {

        return addPhiveValidation(report, document, systemId, vesSet, defaultLayer, franceArtefactsOnly,
            splitFranceArtefacts, true);
    }

    /**
     * Runs a rule set (its XSD first, then its Schematron rules, which phive skips after an XSD error) and
     * adds its findings. With {@code franceArtefactsOnly} the inherited EN 16931 rules are left out, and the
     * XSD errors too unless {@code withSchemaErrors}. Returns whether the document failed the set's XSD.
     */
    private static boolean addPhiveValidation(
        ValidationReport report,
        Document document,
        String systemId,
        IValidationExecutorSet<IValidationSourceXML> vesSet,
        ValidationLayer defaultLayer,
        boolean franceArtefactsOnly,
        boolean splitFranceArtefacts,
        boolean withSchemaErrors) {

        boolean schemaFailed = false;
        Set<ValidationLayer> skippedLayers = EnumSet.noneOf(ValidationLayer.class);
        try {
            ValidationSourceXML source = ValidationSourceXML.create(systemId, document);
            ValidationResultList results = ValidationExecutionManager.executeValidation(vesSet, source);
            for (ValidationResult result : results) {
                String artefact = result.getValidationArtefact() == null
                    ? ""
                    : result.getValidationArtefact().getRuleResourcePath();
                boolean franceArtefact = isFranceCtcRuleArtefact(artefact);
                boolean schema = result.getValidationArtefact() != null
                    && result.getValidationArtefact().getValidationType().getBaseType().isXSD();
                schemaFailed |= schema && result.getErrorList().containsAtLeastOneError();
                if (franceArtefactsOnly && !franceArtefact && !(schema && withSchemaErrors)) {
                    continue;
                }
                ValidationLayer resultLayer = splitFranceArtefacts && franceArtefact
                    ? ValidationLayer.FR_CTC
                    : defaultLayer;
                if (result.getValidity().isSkipped()) {
                    skippedLayers.add(resultLayer);
                }
                List<IError> errors = new ArrayList<>();
                result.getErrorList().forEach(errors::add);
                List<String> schemaLocations = schema && !errors.isEmpty()
                    ? SchemaErrorLocator.locate(executorOf(vesSet, result), document, errors)
                    : List.of();
                for (int index = 0; index < errors.size(); index++) {
                    IError error = errors.get(index);
                    String schemaLocation = schema ? schemaLocations.get(index) : "";
                    String unnamedCode = schema ? ValidationIssue.XSD_CODE : result.getValidity().getID();
                    report.add(
                        severityOf(error),
                        resultLayer,
                        safe(error.getErrorID()).isBlank() ? unnamedCode : error.getErrorID(),
                        safe(error.getErrorText(Locale.ENGLISH)),
                        schemaLocation.isEmpty()
                            ? ValidationLocation.normalize(elementLocation(error, artefact))
                            : schemaLocation,
                        artefact,
                        new ValidationIssueDetails(
                            systemId,
                            schematronTest(error),
                            safe(error.getErrorLevel().toString()))
                    );
                }
            }
            for (ValidationLayer layer : skippedLayers) {
                report.add(Severity.INFO, layer, ValidationIssue.RULES_NOT_RUN_CODE,
                    (layer == ValidationLayer.FR_CTC ? "The France CTC rules" : "The business rules")
                        + " were not run because the XML does not match the schema."
                        + " Correct the XSD errors and validate again.",
                    systemId, vesSet.getID().getAsSingleID());
            }
        } catch (Exception e) {
            String code = defaultLayer == ValidationLayer.FR_CTC
                ? "FR-CTC-PHIVE-ERROR"
                : "PHIVE-ERROR";
            report.add(Severity.FATAL, defaultLayer, code, safe(e.getMessage()), systemId);
        }
        return schemaFailed;
    }

    private static IValidationExecutor<IValidationSourceXML> executorOf(
        IValidationExecutorSet<IValidationSourceXML> vesSet, ValidationResult result) {

        for (IValidationExecutor<IValidationSourceXML> executor : vesSet.getAllExecutors()) {
            if (executor.getValidationArtefact() == result.getValidationArtefact()) {
                return executor;
            }
        }
        return null;
    }

    private static boolean isFranceCtcRuleArtefact(String artefact) {
        String normalized = safe(artefact).toLowerCase(Locale.ROOT);
        return normalized.contains("br-fr-flux2") || normalized.contains("br-fr-cdv");
    }


    private static Severity severityOf(IError error) {
        if (error.getErrorLevel().isError()) {
            return Severity.ERROR;
        }
        if (error.getErrorLevel().isFailure()) {
            return Severity.WARNING;
        }
        return Severity.INFO;
    }

    private static String elementLocation(IError error, String fallback) {
        if (error.hasErrorFieldName()) {
            return error.getErrorFieldName();
        }
        if (error.hasErrorLocation()) {
            return error.getErrorLocation().getAsString();
        }
        return fallback == null ? "" : fallback;
    }

    private static String schematronTest(IError error) {
        return error instanceof SVRLResourceError svrlError ? safe(svrlError.getTest()) : "";
    }

    private static void addOkIfEmpty(ValidationReport report) {
        if (report.issues().isEmpty()) {
            report.add(Severity.OK, ValidationLayer.PHIVE, "OK", "No validation issues found.");
        }
    }


    private static String safe(String value) {
        return value == null ? "" : value;
    }

}
