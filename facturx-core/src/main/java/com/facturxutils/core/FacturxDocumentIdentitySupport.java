package com.facturxutils.core;

import static com.facturxutils.core.FacturxPdfSupport.*;

import com.facturxutils.core.internal.PintSpecification;
import com.facturxutils.core.internal.XmlSupport;
import com.helger.ddd.DocumentDetails;
import com.helger.ddd.DocumentDetailsDeterminator;
import com.helger.ddd.model.DDDSyntaxList;
import com.helger.ddd.model.DDDValueProviderList;
import com.helger.diver.api.coord.DVRCoordinate;
import java.util.Locale;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

final class FacturxDocumentIdentitySupport {

    private static final class DocumentDetailsHolder {
        private static final DocumentDetailsDeterminator INSTANCE = new DocumentDetailsDeterminator(
            DDDSyntaxList.getDefaultSyntaxList(),
            DDDValueProviderList.getDefaultValueProviderList()
        ).addDefaultUnwrappers();
    }

    private static final String FRANCE_FLUX1_GROUP = "fr.ctc.flux1";
    private static final String FRANCE_FLUX10_GROUP = "fr.ctc.flux10";
    private static final String FRANCE_CTC_CIUS_PREFIX =
        "urn:cen.eu:en16931:2017#compliant#urn:peppol:france:billing:cius:";
    private static final String EN16931_CIUS_PREFIX = "urn:cen.eu:en16931:2017#compliant#";
    private static final String DUTCH_CIUS = EN16931_CIUS_PREFIX + "urn:fdc:nen.nl:nlcius:v1.0";
    private static final String ROMANIAN_CIUS_PREFIX = EN16931_CIUS_PREFIX + "urn:efactura.mfinante.ro:CIUS-RO:";
    /** The Serbian CIUS, also with its extension behind it: one rule set covers both. */
    private static final String SERBIAN_CIUS = EN16931_CIUS_PREFIX + "urn:mfin.gov.rs:srbdt:2022";
    private static final String SERBIAN_EXTENSION = SERBIAN_CIUS + "#conformant#urn:mfin.gov.rs:srbdtext:2022";
    /** The Croatian extension, whose published rule set runs the EN 16931 rules as they are. */
    private static final String CROATIA_EXTENSION =
        "urn:cen.eu:en16931:2017#compliant#urn:mfin.gov.hr:cius-2025:1.0#conformant#urn:mfin.gov.hr:ext-2025:1.0";
    private static final String FRANCE_FLUX1_PROFILE_PREFIX =
        "urn.cpro.gouv.fr:1p0:einvoicingextract#";
    private static final String FRANCE_FLUX1_BASE_PROFILE = FRANCE_FLUX1_PROFILE_PREFIX + "Base";
    private static final String FRANCE_FLUX1_FULL_PROFILE = FRANCE_FLUX1_PROFILE_PREFIX + "Full";

    static boolean isFranceCompositeProfile(String artifactId) {
        return safe(artifactId).startsWith("extended-")
            || "facturx-extended".equals(artifactId)
            || "cdar".equals(artifactId);
    }

    static String summarizeGuideline(Document doc) {
        return firstText(doc,
            "string(//*[local-name()='GuidelineSpecifiedDocumentContextParameter']/*[local-name()='ID'])",
            "string(/*[local-name()='Invoice']/*[local-name()='CustomizationID'])",
            "string(/*[local-name()='CreditNote']/*[local-name()='CustomizationID'])");
    }

    private static String firstText(Document document, String... expressions) {
        for (String expression : expressions) {
            String value = XmlSupport.text(document, expression);
            if (!value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    private static Element firstDirectChild(Element parent, String namespace, String localName) {
        if (parent == null) {
            return null;
        }
        NodeList nodes = parent.getChildNodes();
        for (int index = 0; index < nodes.getLength(); index++) {
            Node node = nodes.item(index);
            if (node instanceof Element element
                && localName.equals(element.getLocalName())
                && namespace.equals(element.getNamespaceURI())) {
                return element;
            }
        }
        return null;
    }
    static FacturxService.DocumentIdentity documentIdentity(Document document, FacturxService.PdfHybridIdentity hybridIdentity) {
        return documentIdentity(document, hybridIdentity, determineDocumentDetails(document));
    }

    static DocumentDetails determineDocumentDetails(Document document) {
        return DocumentDetailsHolder.INSTANCE.findDocumentDetails(document.getDocumentElement());
    }

    static FacturxService.DocumentIdentity documentIdentity(Document document, FacturxService.PdfHybridIdentity hybridIdentity,
        DocumentDetails details) {
        String syntaxId = details == null ? "" : safe(details.getSyntaxID());
        String profileName = details == null ? "" : safe(details.getProfileName());
        String dddVesId = details == null ? "" : safe(details.getVESID());

        FacturxService.DocumentIdentity ebInterface = EbInterfaceSupport.identity(document);
        if (ebInterface != null) {
            return ebInterface;
        }

        FacturxService.FranceFluxVesid franceFlux = franceFluxVesid(document);
        if (franceFlux != null) {
            return new FacturxService.DocumentIdentity(
                franceFlux.syntaxId(),
                franceFlux.profileName(),
                franceFlux.vesId()
            );
        }

        FacturxService.FacturxVesid facturx = facturxVesid(document, syntaxId, hybridIdentity);
        if (facturx != null) {
            return new FacturxService.DocumentIdentity(
                syntaxId.isBlank() ? "cii" : syntaxId,
                facturx.profileName(),
                facturx.vesId()
            );
        }
        FacturxService.FacturxVesid national = nationalVesid(document);
        if (national != null) {
            return new FacturxService.DocumentIdentity(syntaxId, national.profileName(), national.vesId());
        }
        if (!dddVesId.isBlank()) {
            return new FacturxService.DocumentIdentity(syntaxId, profileName, dddVesId);
        }
        FacturxService.FacturxVesid franceCtc = franceCtcFallbackVesid(document, syntaxId);
        if (franceCtc != null) {
            return new FacturxService.DocumentIdentity(
                syntaxId,
                franceCtc.profileName(),
                franceCtc.vesId()
            );
        }
        return new FacturxService.DocumentIdentity(syntaxId, profileName, "");
    }

    /**
     * The national rule set in force for the invoice's specification (BT-24), or null. DDD names some of these
     * sets without a version, which phive would resolve to a release that has not started yet, and not the others.
     */
    private static FacturxService.FacturxVesid nationalVesid(Document document) {
        String specification = summarizeGuideline(document).strip();
        String syntax = invoiceSyntax(document);
        if (PintSpecification.isUnitedArabEmirates(specification)) {
            return pintAeVesid(syntax, PintSpecification.isSelfBilling(specification));
        }
        String groupId;
        String name;
        if (DUTCH_CIUS.equals(specification)) {
            groupId = "org.simplerinvoicing";
            name = "NLCIUS";
        } else if (specification.startsWith(ROMANIAN_CIUS_PREFIX) && !specification.contains("#conformant#")) {
            groupId = "ro.gov.mfinante.cius-ro";
            name = "CIUS-RO";
        } else if (CROATIA_EXTENSION.equals(specification)) {
            groupId = "hr.gov.porezna.eracun";
            name = "HR eRačun";
        } else if (SERBIAN_CIUS.equals(specification) || SERBIAN_EXTENSION.equals(specification)) {
            groupId = "rs.gov.mfin.srbdt";
            name = "SRBDT";
        } else {
            return null;
        }
        boolean dutch = "org.simplerinvoicing".equals(groupId);
        String artifactId = switch (syntax) {
            case "ubl" -> dutch ? "invoice" : "ubl-invoice";
            case "ubl-creditnote" -> dutch ? "creditnote" : "ubl-creditnote";
            // Only the Dutch rules exist for CII.
            case "cii" -> dutch ? "nlcius-cii" : "";
            default -> "";
        };
        String vesId = FacturxValidationRegistrySupport.latestVesId(groupId, artifactId);
        if (vesId.isBlank()) {
            return null;
        }
        String kind = switch (syntax) {
            case "ubl" -> " UBL Invoice";
            case "ubl-creditnote" -> " UBL Credit Note";
            default -> " CII";
        };
        return new FacturxService.FacturxVesid(vesId, name + kind);
    }

    /** The rules of the United Arab Emirates (Peppol PINT AE), which exist for UBL only. */
    private static FacturxService.FacturxVesid pintAeVesid(String syntax, boolean selfBilling) {
        String artifactId = switch (syntax) {
            case "ubl" -> "invoice";
            case "ubl-creditnote" -> "creditnote";
            default -> "";
        };
        if (artifactId.isEmpty()) {
            return null;
        }
        String vesId = FacturxValidationRegistrySupport.latestVesId("org.peppol.pint.ae",
            artifactId + (selfBilling ? "-self-billing" : ""));
        return vesId.isBlank() ? null : new FacturxService.FacturxVesid(vesId, "Peppol PINT AE "
            + (selfBilling ? "Self-Billing " : "") + ("invoice".equals(artifactId) ? "Invoice" : "Credit Note"));
    }

    /** {@code ubl}, {@code ubl-creditnote} or {@code cii}, as EN 16931 names its syntaxes, or empty. */
    private static String invoiceSyntax(Document document) {
        FacturxService.FacturxVesid en16931 = en16931Vesid(document);
        return en16931 == null ? "" : en16931.vesId().split(":")[1];
    }

    /**
     * Detects the two France PPF formats that are not represented in the DDD syntax catalog.
     * Flux 1 uses the CII BT-24/UBL CustomizationID trajectory value, while Flux 10 is the
     * namespace-less Report format.
     */
    private static FacturxService.FranceFluxVesid franceFluxVesid(Document document) {
        Element root = document.getDocumentElement();
        if (root == null) {
            return null;
        }

        String rootName = safe(root.getLocalName());
        if ("Report".equals(rootName) && safe(root.getNamespaceURI()).isBlank()) {
            return new FacturxService.FranceFluxVesid(
                "report",
                "France PPF Flux 10 e-reporting",
                latestFranceFluxVesId(FRANCE_FLUX10_GROUP, "report"));
        }

        String profile = flux1Profile(root, rootName);
        if (!FRANCE_FLUX1_BASE_PROFILE.equals(profile) && !FRANCE_FLUX1_FULL_PROFILE.equals(profile)) {
            return null;
        }

        String trajectory = FRANCE_FLUX1_BASE_PROFILE.equals(profile) ? "demarrage" : "cible";
        String trajectoryLabel = "demarrage".equals(trajectory) ? "Démarrage" : "Cible";
        if ("CrossIndustryInvoice".equals(rootName)
            && "urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100"
                .equals(safe(root.getNamespaceURI()))) {
            return new FacturxService.FranceFluxVesid(
                "cii",
                "France PPF Flux 1 CII " + trajectoryLabel,
                latestFranceFluxVesId(FRANCE_FLUX1_GROUP, "cii-" + trajectory));
        }
        if ("Invoice".equals(rootName)
            && "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2"
                .equals(safe(root.getNamespaceURI()))) {
            return new FacturxService.FranceFluxVesid(
                "ubl",
                "France PPF Flux 1 UBL Invoice " + trajectoryLabel,
                latestFranceFluxVesId(FRANCE_FLUX1_GROUP, "ubl-invoice-" + trajectory));
        }
        if ("CreditNote".equals(rootName)
            && "urn:oasis:names:specification:ubl:schema:xsd:CreditNote-2"
                .equals(safe(root.getNamespaceURI()))) {
            return new FacturxService.FranceFluxVesid(
                "ubl",
                "France PPF Flux 1 UBL Credit Note " + trajectoryLabel,
                latestFranceFluxVesId(FRANCE_FLUX1_GROUP, "ubl-creditnote-" + trajectory));
        }
        return null;
    }

    /**
     * Follows the newest Flux rule set shipped by phive-rules-france. If the dependency ever stops
     * registering the artefact, the unversioned ID still routes as Flux and reports VESID-NOT-REGISTERED.
     */
    private static String latestFranceFluxVesId(String groupId, String artifactId) {
        String vesId = FacturxValidationRegistrySupport.latestVesId(groupId, artifactId);
        return vesId.isBlank() ? groupId + ":" + artifactId : vesId;
    }

    private static String flux1Profile(Element root, String rootName) {
        if ("CrossIndustryInvoice".equals(rootName)) {
            return firstDirectText(
                root,
                "urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100",
                "ExchangedDocumentContext",
                "urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100",
                "GuidelineSpecifiedDocumentContextParameter",
                "ID");
        }
        if ("Invoice".equals(rootName) || "CreditNote".equals(rootName)) {
            return firstDirectText(
                root,
                "urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2",
                "CustomizationID");
        }
        return "";
    }

    private static String firstDirectText(
        Element parent,
        String parentNamespace,
        String parentName,
        String childNamespace,
        String childName,
        String valueName) {

        Element outer = firstDirectChild(parent, parentNamespace, parentName);
        Element inner = firstDirectChild(outer, childNamespace, childName);
        Element value = firstDirectChild(inner, childNamespace, valueName);
        return value == null ? "" : safe(value.getTextContent()).strip();
    }

    private static String firstDirectText(Element parent, String namespace, String name) {
        Element child = firstDirectChild(parent, namespace, name);
        return child == null ? "" : safe(child.getTextContent()).strip();
    }

    static boolean isFranceFluxVesId(String vesId) {
        String normalized = safe(vesId);
        return normalized.startsWith(FRANCE_FLUX1_GROUP + ":")
            || normalized.startsWith(FRANCE_FLUX10_GROUP + ":");
    }

    private static FacturxService.FacturxVesid franceCtcFallbackVesid(Document document, String syntaxId) {
        String guideline = summarizeGuideline(document);
        boolean extended = isExtendedProfile(guideline);
        boolean cdar = isCdar(document, syntaxId);
        if (!extended && !cdar) {
            return null;
        }

        String artifactId = franceCtcArtifactId(document, extended);
        String vesId = FacturxValidationRegistrySupport.latestFranceCtcVesId(artifactId);
        if (vesId.isBlank()) {
            return null;
        }
        String label = switch (artifactId) {
            case "extended-cii" -> "France CTC Extended CII";
            case "extended-ubl-invoice" -> "France CTC Extended UBL Invoice";
            case "extended-ubl-creditnote" -> "France CTC Extended UBL Credit Note";
            case "cdar" -> "France CTC CDAR";
            default -> "France CTC";
        };
        return new FacturxService.FacturxVesid(vesId, label);
    }

    static FacturxService.FacturxVesid franceCtcCiusComplianceVesid(Document document, String guideline) {
        return safe(guideline).toLowerCase(Locale.ROOT).startsWith(FRANCE_CTC_CIUS_PREFIX)
            ? en16931Vesid(document) : null;
    }

    /**
     * The EN 16931 rule set for a specification (BT-24) that has no rule set of its own here, or null. A CIUS only
     * restricts EN 16931, so every EN 16931 rule holds for it. An extension may allow what EN 16931 forbids, so it
     * is left out unless its own rule set is known to run the EN 16931 rules unchanged.
     */
    static FacturxService.FacturxVesid en16931BaseVesid(Document document, String specification) {
        boolean restricted = specification.startsWith(EN16931_CIUS_PREFIX) && !specification.contains("#conformant#");
        return restricted || CROATIA_EXTENSION.equals(specification) ? en16931Vesid(document) : null;
    }

    private static FacturxService.FacturxVesid en16931Vesid(Document document) {
        Element root = document.getDocumentElement();
        if (root == null) {
            return null;
        }
        String rootName = safe(root.getLocalName());
        String namespace = safe(root.getNamespaceURI());
        if ("Invoice".equals(rootName)
            && "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2".equals(namespace)) {
            return new FacturxService.FacturxVesid("eu.cen.en16931:ubl:latest", "France CTC UBL Invoice");
        }
        if ("CreditNote".equals(rootName)
            && "urn:oasis:names:specification:ubl:schema:xsd:CreditNote-2".equals(namespace)) {
            return new FacturxService.FacturxVesid("eu.cen.en16931:ubl-creditnote:latest", "France CTC UBL Credit Note");
        }
        if ("CrossIndustryInvoice".equals(rootName)
            && "urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100".equals(namespace)) {
            return new FacturxService.FacturxVesid("eu.cen.en16931:cii:latest", "France CTC CII");
        }
        return null;
    }

    static void addDddProfileInfo(ValidationReport report, FacturxService.DocumentIdentity identity, String systemId) {
        if (!identity.vesId().isBlank()) {
            report.add(Severity.INFO, ValidationLayer.DDD, "VESID", identity.vesId(),
                dddDisplayContext(identity, systemId));
            return;
        }

        if (identity.syntaxId().isBlank() && identity.profileName().isBlank()) {
            return;
        }

        report.add(Severity.INFO, ValidationLayer.DDD, "DOCUMENT-DETAILS", dddDetailsMessage(identity),
            dddDisplayContext(identity, systemId));
    }

    private static String dddDetailsMessage(FacturxService.DocumentIdentity identity) {
        if (identity.profileName().isBlank()) {
            return identity.syntaxId();
        }
        if (identity.syntaxId().isBlank()) {
            return identity.profileName();
        }
        return identity.syntaxId() + " / " + identity.profileName();
    }

    private static String dddDisplayContext(FacturxService.DocumentIdentity identity, String systemId) {
        if (!identity.profileName().isBlank()) {
            return identity.profileName();
        }
        if (!identity.syntaxId().isBlank()) {
            return identity.syntaxId();
        }
        return systemId;
    }

    private static FacturxService.FacturxVesid facturxVesid(
        Document document,
        String syntaxId,
        FacturxService.PdfHybridIdentity hybridIdentity) {

        if (!isCii(document, syntaxId)) {
            return null;
        }

        String guideline = summarizeGuideline(document).toLowerCase(Locale.ROOT);
        String profile = profileFromGuideline(guideline);
        if (profile.isBlank()) {
            profile = hybridIdentity.profile();
        }
        if (profile.isBlank()) {
            return null;
        }

        boolean explicitFacturx = guideline.contains("factur-x");
        boolean explicitZugferd = guideline.contains("zugferd");
        if (!explicitFacturx && !explicitZugferd
            && hybridIdentity.standard() != FacturxService.PdfHybridStandard.FACTUR_X
            && hybridIdentity.standard() != FacturxService.PdfHybridStandard.ZUGFERD) {
            return null;
        }

        boolean zugferd = hybridIdentity.standard() == FacturxService.PdfHybridStandard.ZUGFERD
            || (hybridIdentity.standard() == FacturxService.PdfHybridStandard.NONE && explicitZugferd);
        String group = zugferd ? "de.zugferd" : "fr.factur-x";
        String vesId = FacturxValidationRegistrySupport.latestVesId(group, profile);
        if (vesId.isBlank()) {
            return null;
        }
        String label = zugferd ? "ZUGFeRD" : "Factur-X";
        return new FacturxService.FacturxVesid(vesId, label + " " + profileLabel(profile));
    }

    static String franceCtcArtifactId(Document document, FacturxService.DocumentIdentity identity) {
        String facturxArtifactId = franceCtcFacturxArtifactId(identity.vesId());
        if (!facturxArtifactId.isBlank()
            && !FacturxValidationRegistrySupport.latestVesId(
                FacturxValidationRegistrySupport.FRANCE_CTC_GROUP, facturxArtifactId).isBlank()) {
            return facturxArtifactId;
        }
        boolean extended = isExtendedProfile(identity.profileName()) || isExtendedProfile(summarizeGuideline(document));
        return franceCtcArtifactId(document, extended);
    }

    /**
     * The France CTC set that releases older than a Factur-X profile's own set (fr.ctc:facturx-*, from 1.4-04 on)
     * run on its XML: the CII set, or the EXTENDED-CTC-FR CII set for Factur-X EXTENDED; empty for any other set.
     */
    static String franceCtcOlderReleaseArtifactId(Document document, String franceArtifactId) {
        if (!safe(franceArtifactId).startsWith("facturx-")) {
            return "";
        }
        return franceCtcArtifactId(document, "facturx-extended".equals(franceArtifactId));
    }

    /**
     * phive-rules-france 4.6 registers dedicated France CTC sets for the Factur-X BASIC WL,
     * EN 16931 and EXTENDED profiles. Minimum and Basic have no such set and keep the plain CII route.
     */
    private static String franceCtcFacturxArtifactId(String vesId) {
        DVRCoordinate coordinate = DVRCoordinate.parseOrNull(safe(vesId));
        if (coordinate == null) {
            return "";
        }
        String group = coordinate.getGroupID();
        if (!"fr.factur-x".equals(group) && !"de.zugferd".equals(group)) {
            return "";
        }
        return switch (coordinate.getArtifactID()) {
            case "basicwl", "en16931", "extended" -> "facturx-" + coordinate.getArtifactID();
            default -> "";
        };
    }

    static String franceCtcArtifactId(Document document, boolean extended) {
        String documentName = document.getDocumentElement().getLocalName();
        if ("CrossIndustryInvoice".equals(documentName)) {
            return extended ? "extended-cii" : "cii";
        }
        if ("Invoice".equals(documentName)) {
            return extended ? "extended-ubl-invoice" : "ubl-invoice";
        }
        if ("CreditNote".equals(documentName)) {
            return extended ? "extended-ubl-creditnote" : "ubl-creditnote";
        }
        if (isCdar(document, "")) {
            return "cdar";
        }
        return "";
    }

    private static boolean isExtendedProfile(String value) {
        return safe(value).toLowerCase(Locale.ROOT).contains("extended");
    }

    static boolean isCii(Document document, String syntaxId) {
        return "cii".equals(syntaxId) || "CrossIndustryInvoice".equals(document.getDocumentElement().getLocalName());
    }

    static boolean isCdar(Document document, String syntaxId) {
        String rootName = document.getDocumentElement().getLocalName();
        return "cdar".equalsIgnoreCase(syntaxId)
            || "CrossDomainAcknowledgementAndResponse".equals(rootName)
            || (rootName != null && rootName.toUpperCase(Locale.ROOT).contains("CDAR"));
    }

    private static String profileFromGuideline(String guideline) {
        String profile = profileKeyFromGuideline(guideline);
        return switch (profile) {
            case "minimum", "basicwl", "basic", "extended", "en16931" -> profile;
            default -> "";
        };
    }

    private static String profileLabel(String profile) {
        return switch (profile) {
            case "minimum" -> "Minimum";
            case "basicwl" -> "Basic WL";
            case "basic" -> "Basic";
            case "extended" -> "Extended";
            default -> "EN 16931";
        };
    }


}
