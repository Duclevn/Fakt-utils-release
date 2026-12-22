package com.facturxutils.core;

import com.facturxutils.core.internal.XmlSupport;
import com.helger.ddd.DocumentDetails;
import com.helger.collection.commons.CommonsArrayList;
import com.helger.base.state.ESuccess;
import com.helger.peppolid.IIdentifier;
import com.helger.peppolid.IDocumentTypeIdentifier;
import com.helger.peppolid.IProcessIdentifier;
import com.helger.peppolid.factory.PeppolIdentifierFactory;
import com.helger.peppolid.codelist.ECodeListItemState;
import com.helger.peppolid.peppol.pidscheme.IPeppolParticipantIdentifierScheme;
import com.helger.peppolid.peppol.pidscheme.PeppolParticipantIdentifierSchemeManager;
import com.helger.peppolid.peppol.doctype.EPredefinedDocumentTypeIdentifier;
import com.helger.peppolid.peppol.doctype.IPeppolPredefinedDocumentTypeIdentifier;
import com.helger.peppolid.peppol.doctype.PredefinedDocumentTypeIdentifierManager;
import com.helger.peppolid.peppol.process.IPeppolPredefinedProcessIdentifier;
import com.helger.peppolid.peppol.process.PredefinedProcessIdentifierManager;
import com.helger.peppol.smp.ESMPTransportProfile;
import com.helger.smpclient.peppol.PeppolWildcardSelector;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceConfigurationError;
import java.util.concurrent.atomic.AtomicReference;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

public final class PeppolService {
    private static final String CII_NS =
        "urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100";
    private static final String RAM_NS =
        "urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100";
    private static final String UBL_INVOICE_NS =
        "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2";
    private static final String UBL_CREDIT_NOTE_NS =
        "urn:oasis:names:specification:ubl:schema:xsd:CreditNote-2";
    private static final String UBL_CAC_NS =
        "urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2";
    private static final String UBL_CBC_NS =
        "urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2";
    private static final String PARTICIPANT_META_SCHEME = "iso6523-actorid-upis";
    private static final String NON_REGISTRABLE_CODDEST = "0205";
    private static final String FACTUR_X_PDF_XML_DOCUMENT_TYPE =
        identifierText(EPredefinedDocumentTypeIdentifier
            ._CEN_EU_EN16931_2017_CONFORMANT_PEPPOL_FRANCE_BILLING_FACTUR_X_1_0);
    private static final String PEPPOL_AS4_V2_TRANSPORT =
        ESMPTransportProfile.TRANSPORT_PROFILE_PEPPOL_AS4_V2.getID();

    private final PeppolNetworkClient networkClient;
    private final Clock clock;

    public PeppolService() {
        this(new HelgerPeppolNetworkClient(), Clock.systemUTC());
    }

    PeppolService(PeppolNetworkClient networkClient, Clock clock) {
        this.networkClient = networkClient;
        this.clock = clock;
    }

    public List<PeppolEndpointCandidate> findEndpoints(byte[] xml) {
        FacturxService.requireXmlWithinLimit(xml);
        return findEndpoints(XmlSupport.parse(xml));
    }

    static List<PeppolEndpointCandidate> findEndpoints(Document document) {
        return List.of(
            endpoint(document, PeppolParty.SELLER),
            endpoint(document, PeppolParty.BUYER));
    }

    public String determineDocumentTypeIdentifier(byte[] xml) {
        FacturxService.requireXmlWithinLimit(xml);
        return determineDocumentTypeIdentifier(
            FacturxService.determineDocumentDetails(XmlSupport.parse(xml)));
    }

    static String determineDocumentTypeIdentifier(DocumentDetails details) {
        return details == null || !details.hasDocumentTypeID()
            ? ""
            : identifierText(details.getDocumentTypeID());
    }

    /**
     * Returns the raw DDD process identifier candidate for a standalone XML
     * invoice.  A hybrid PDF intentionally has no transport process here: the
     * embedded CII BusinessProcess value is an invoice payload field and is
     * not, by itself, proof of the SMP process used to transmit the PDF.
     */
    public String determineProcessIdentifier(byte[] xml) {
        FacturxService.requireXmlWithinLimit(xml);
        return determineProcessIdentifier(FacturxService.determineDocumentDetails(XmlSupport.parse(xml)));
    }

    static String determineProcessIdentifier(DocumentDetails details) {
        return details == null || !details.hasProcessID()
            ? ""
            : identifierText(details.getProcessID());
    }

    /**
     * Determines the Peppol transport document type for an opened invoice.
     * A recognized Factur-X hybrid PDF with an explicit France CTC buyer
     * routing scheme ({@code 0225}) is sent as the French {@code pdf+xml}
     * hybrid document, rather than as its embedded CII XML payload.  A
     * recognized Factur-X PDF without that routing context remains unresolved;
     * standalone XML keeps its DDD-derived identifier.
     */
    public String determineDocumentTypeIdentifier(FacturxDocument document) {
        return determineDocumentTypeIdentifier(document,
            document == null ? "" : determineDocumentTypeIdentifier(document.originalXml()));
    }

    public String determineDocumentTypeIdentifier(FacturxDocument document,
        String xmlDocumentTypeIdentifier) {
        if (document == null) {
            return "";
        }
        InvoiceSummary summary = document.summary();
        if (document.sourceType() == InvoiceSourceType.PDF && summary != null
            && isRecognizedFacturxProfile(summary.profileName())
            && hasFranceCtcBuyerRouting(document)) {
            return FACTUR_X_PDF_XML_DOCUMENT_TYPE;
        }
        if (document.sourceType() == InvoiceSourceType.PDF) {
            // The embedded XML is payload data; it cannot replace the
            // transport identity of an unknown hybrid PDF container.
            return "";
        }
        return xmlDocumentTypeIdentifier == null ? "" : xmlDocumentTypeIdentifier;
    }

    /**
     * Determines the transport process used when checking SMP compatibility.
     * For standalone XML this returns the raw DDD BT-23/ProfileID process
     * identifier.  Compatibility validation separately checks exact membership
     * in the concrete DTI's authoritative, non-removed process set; a BT-23
     * that is not a process URN (a French business process code such as S1)
     * leaves the transport process unresolved.  For a
     * Factur-X hybrid PDF it remains unresolved by design; the compatibility
     * result exposes the allowed active processes advertised for the selected
     * pdf+xml registration instead.
     */
    public String determineProcessIdentifier(FacturxDocument document) {
        if (document == null || document.sourceType() == InvoiceSourceType.PDF) {
            return "";
        }
        byte[] xml = document.originalXml();
        return xml == null ? "" : determineProcessIdentifier(xml);
    }

    public PeppolInvoiceSupport invoiceSupport(String invoiceDocumentType,
        Collection<PeppolLookupResult> results, boolean checking) {
        return compatibility(invoiceDocumentType, "", results, checking).documentTypeStatus();
    }

    /**
     * Evaluates document publication and advertised process/endpoint metadata
     * separately.  The exact document-type comparison is case-sensitive for
     * both scheme and value.  If no exact registration is present, Helger's
     * Policy 4.4 wildcard selector is used so syntax, version, scheme and
     * greatest-number-of-matching-CustomizationID-parts rules remain delegated
     * to the standards implementation.
     */
    public PeppolCompatibility compatibility(String invoiceDocumentType, String requestedProcess,
        Collection<PeppolLookupResult> results, boolean checking) {
        String process = requestedProcess == null ? "" : requestedProcess;
        if (checking) {
            return new PeppolCompatibility(PeppolInvoiceSupport.CHECKING, "",
                PeppolDocumentTypeMatchKind.NONE, process,
                PeppolProcessEndpointSupport.CHECKING, "Participant lookup in progress.", List.of());
        }

        IDocumentTypeIdentifier invoiceIdentifier = parseDocumentTypeIdentifier(invoiceDocumentType);
        if (invoiceIdentifier == null || results == null || results.isEmpty()) {
            return unknownCompatibility(process, "Invoice document type or SMP lookup result is unavailable.");
        }

        boolean conclusiveResult = false;
        boolean inconclusiveResult = false;
        for (PeppolLookupResult result : results) {
            if (result == null) {
                inconclusiveResult = true;
                continue;
            }
            if (result.status() == PeppolStatus.NOT_REGISTERED) {
                conclusiveResult = true;
                continue;
            }
            if (result.status() != PeppolStatus.REGISTERED) {
                inconclusiveResult = true;
                continue;
            }
            conclusiveResult = true;
            DocumentTypeMatch match = selectDocumentType(invoiceIdentifier,
                result.discoveryDetails().documentTypes());
            if (match != null) {
                return endpointCompatibility(result, process, match);
            }
        }

        if (conclusiveResult && !inconclusiveResult) {
            return new PeppolCompatibility(PeppolInvoiceSupport.NOT_SUPPORTED, "",
                PeppolDocumentTypeMatchKind.NONE, process,
                PeppolProcessEndpointSupport.UNKNOWN,
                "The SMP does not publish the invoice document type.", List.of());
        }
        return unknownCompatibility(process,
            "The SMP document-type result is inconclusive because one or more lookups failed.");
    }

    /**
     * Alias with an explicit verb for clients that prefer a result-oriented
     * API name.
     *
     * @deprecated no caller uses it; call {@link #compatibility} instead
     */
    @Deprecated
    public PeppolCompatibility evaluateCompatibility(String invoiceDocumentType, String requestedProcess,
        Collection<PeppolLookupResult> results, boolean checking) {
        return compatibility(invoiceDocumentType, requestedProcess, results, checking);
    }

    /** Convenience overload for callers with no process context. */
    public PeppolCompatibility compatibility(String invoiceDocumentType,
        Collection<PeppolLookupResult> results, boolean checking) {
        return compatibility(invoiceDocumentType, "", results, checking);
    }

    private static PeppolCompatibility endpointCompatibility(PeppolLookupResult result,
        String suppliedProcess, DocumentTypeMatch match) {
        // BT-23 is the Peppol process only where the invoice says so with a process URN; a CII invoice can hold a
        // business process code there instead (France's S1, B1, M1 and the like), which chooses no endpoint.
        String requestedProcess = suppliedProcess.isBlank() || isPeppolProcessUrn(suppliedProcess) ? suppliedProcess : "";
        String businessProcessNote = requestedProcess.equals(suppliedProcess) ? ""
            : "The invoice's business process (BT-23) " + processValue(suppliedProcess)
                + " is not a Peppol transport process. ";
        PeppolDiscoveryDetails details = result.discoveryDetails();
        IPeppolPredefinedDocumentTypeIdentifier invoiceDefinition = match.invoiceDefinition();
        IPeppolPredefinedDocumentTypeIdentifier definition = match.processDefinition();
        if (invoiceDefinition != null && invoiceDefinition.getState() == ECodeListItemState.REMOVED) {
            return new PeppolCompatibility(PeppolInvoiceSupport.NOT_SUPPORTED,
                match.registration(), match.kind(), requestedProcess,
                PeppolProcessEndpointSupport.NOT_SUPPORTED,
                "The matched Peppol document type is removed from the current eDEC code list; "
                    + "it cannot establish current compatibility.", List.of());
        }
        if (invoiceDefinition != null && isAbstract(invoiceDefinition)) {
            return new PeppolCompatibility(PeppolInvoiceSupport.NOT_SUPPORTED,
                match.registration(), match.kind(), requestedProcess,
                PeppolProcessEndpointSupport.NOT_SUPPORTED,
                "The matched Peppol document type is abstract and cannot be used as a concrete invoice type.",
                List.of());
        }
        IPeppolPredefinedDocumentTypeIdentifier registrationDefinition = match.registrationDefinition();
        if (registrationDefinition != null
            && registrationDefinition.getState() == ECodeListItemState.REMOVED) {
            return new PeppolCompatibility(PeppolInvoiceSupport.NOT_SUPPORTED,
                match.registration(), match.kind(), requestedProcess,
                PeppolProcessEndpointSupport.NOT_SUPPORTED,
                "The matched SMP document-type registration is removed from the current eDEC code list; "
                    + "it cannot establish current compatibility.", List.of());
        }

        List<String> allowedProcesses = allowedProcessIdentifiers(definition);
        List<PeppolEndpointDetails> documentEndpoints = details.billingEndpoints().stream()
            .filter(endpoint -> sameIdentifier(endpoint.documentType(), match.registration()))
            .toList();
        PeppolEndpointMetadataStatus metadataStatus = details.endpointMetadataStatus(match.registration());
        List<PeppolEndpointDetails> allowedDocumentEndpoints = documentEndpoints.stream()
            .filter(endpoint -> allowedProcesses.contains(endpoint.process()))
            .toList();
        List<PeppolEndpointDetails> activeDocumentEndpoints = allowedDocumentEndpoints.stream()
            .filter(PeppolEndpointDetails::active)
            .filter(PeppolService::isCurrentPeppolTransport)
            .toList();

        String lifecycleNote = businessProcessNote + definitionLifecycleNote(definition);

        boolean selectedProcess = !requestedProcess.isBlank() && allowedProcesses.contains(requestedProcess);
        if (!requestedProcess.isBlank() && !selectedProcess) {
            String processes = activeDocumentEndpoints.stream()
                .map(PeppolEndpointDetails::process)
                .filter(process -> !process.isBlank())
                .distinct()
                .sorted()
                .toList()
                .stream()
                .reduce((left, right) -> left + ", " + right)
                .orElse("none");
            PeppolProcessEndpointSupport status = definition == null
                ? PeppolProcessEndpointSupport.UNKNOWN : PeppolProcessEndpointSupport.NOT_SUPPORTED;
            String reason = definition == null
                ? lifecycleNote + "The concrete document type definition is unavailable, so the supplied "
                    + "process cannot be verified."
                : lifecycleNote + "The supplied process is not an allowed process for the matched document type; "
                    + "choose one of the allowed processes. Active allowed AS4 v2 processes: " + processes + ".";
            return new PeppolCompatibility(PeppolInvoiceSupport.SUPPORTED,
                match.registration(), match.kind(), requestedProcess,
                status, reason,
                activeDocumentEndpoints);
        }

        if (documentEndpoints.isEmpty() && metadataStatus != PeppolEndpointMetadataStatus.FETCHED) {
            return new PeppolCompatibility(PeppolInvoiceSupport.SUPPORTED,
                match.registration(), match.kind(), requestedProcess,
                PeppolProcessEndpointSupport.UNKNOWN,
                lifecycleNote + "The document type is published, but SMP process/endpoint metadata is unavailable.",
                activeDocumentEndpoints);
        }

        if (requestedProcess.isBlank()) {
            String processes = activeDocumentEndpoints.stream()
                .map(PeppolEndpointDetails::process)
                .filter(process -> !process.isBlank())
                .distinct()
                .sorted()
                .toList()
                .stream()
                .reduce((left, right) -> left + ", " + right)
                .orElse("none");
            String allowed = allowedProcesses.isEmpty()
                ? "No authoritative allowed process set is available from the bundled eDEC definition"
                : "Active allowed AS4 v2 processes: " + processes;
            return new PeppolCompatibility(PeppolInvoiceSupport.SUPPORTED,
                match.registration(), match.kind(), requestedProcess,
                unresolvedProcessStatus(definition, activeDocumentEndpoints, metadataStatus),
                lifecycleNote + "The transport process is unresolved; select an allowed process. " + allowed + ".",
                activeDocumentEndpoints);
        }

        List<PeppolEndpointDetails> processEndpoints = allowedDocumentEndpoints.stream()
            .filter(endpoint -> requestedProcess.equals(endpoint.process()))
            .toList();
        if (processEndpoints.isEmpty()) {
            return new PeppolCompatibility(PeppolInvoiceSupport.SUPPORTED,
                match.registration(), match.kind(), requestedProcess,
                PeppolProcessEndpointSupport.NOT_SUPPORTED,
                lifecycleNote + "The document type is published, but no endpoint advertises the requested "
                    + "allowed process.",
                activeDocumentEndpoints);
        }
        List<PeppolEndpointDetails> activeProcessEndpoints = processEndpoints.stream()
            .filter(PeppolEndpointDetails::active)
            .filter(PeppolService::isCurrentPeppolTransport)
            .toList();
        if (activeProcessEndpoints.isEmpty()) {
            return new PeppolCompatibility(PeppolInvoiceSupport.SUPPORTED,
                match.registration(), match.kind(), requestedProcess,
                PeppolProcessEndpointSupport.NOT_SUPPORTED,
                lifecycleNote + "The document type and process are published, but no active advertised "
                    + "Peppol AS4 v2 endpoint metadata is available.",
                List.of());
        }
        return new PeppolCompatibility(PeppolInvoiceSupport.SUPPORTED,
            match.registration(), match.kind(), requestedProcess,
            PeppolProcessEndpointSupport.SUPPORTED,
            lifecycleNote + "The document type and requested process have active advertised Peppol AS4 v2 "
                + "endpoint metadata.",
            activeProcessEndpoints);
    }

    private static boolean isCurrentPeppolTransport(PeppolEndpointDetails endpoint) {
        return PEPPOL_AS4_V2_TRANSPORT.equals(endpoint.transportProfile());
    }

    private static boolean hasFranceCtcBuyerRouting(FacturxDocument document) {
        byte[] xml = document.originalXml();
        if (xml == null) {
            return false;
        }
        FacturxService.requireXmlWithinLimit(xml);
        return findEndpoints(XmlSupport.parse(xml)).stream()
            .filter(endpoint -> endpoint.party() == PeppolParty.BUYER)
            .findFirst()
            .map(endpoint -> endpoint.eligible() && "0225".equals(endpoint.scheme()))
            .orElse(false);
    }

    private static boolean isRecognizedFacturxProfile(String profileName) {
        return switch (profileName == null ? "" : profileName) {
            case "Factur-X Minimum", "Factur-X Basic WL", "Factur-X Basic",
                "Factur-X Extended", "Factur-X EN 16931" -> true;
            default -> false;
        };
    }

    /** A Peppol process identifier names a URN, such as urn:fdc:peppol.eu:2017:poacc:billing:01:1.0. */
    static boolean isPeppolProcessUrn(String process) {
        return processValue(process).regionMatches(true, 0, "urn:", 0, 4);
    }

    private static String processValue(String process) {
        int separator = process.indexOf("::");
        return (separator < 0 ? process : process.substring(separator + 2)).strip();
    }

    private static PeppolProcessEndpointSupport unresolvedProcessStatus(
        IPeppolPredefinedDocumentTypeIdentifier definition,
        List<PeppolEndpointDetails> activeDocumentEndpoints,
        PeppolEndpointMetadataStatus metadataStatus) {
        if (definition == null) {
            return PeppolProcessEndpointSupport.UNKNOWN;
        }
        return activeDocumentEndpoints.isEmpty()
            ? metadataStatus == PeppolEndpointMetadataStatus.FETCHED
                ? PeppolProcessEndpointSupport.NOT_SUPPORTED
                : PeppolProcessEndpointSupport.UNKNOWN
            : PeppolProcessEndpointSupport.AVAILABLE_REQUIRES_SELECTION;
    }

    private static PeppolCompatibility unknownCompatibility(String requestedProcess, String reason) {
        return new PeppolCompatibility(PeppolInvoiceSupport.UNKNOWN, "",
            PeppolDocumentTypeMatchKind.NONE, requestedProcess,
            PeppolProcessEndpointSupport.UNKNOWN, reason, List.of());
    }

    private static DocumentTypeMatch selectDocumentType(IDocumentTypeIdentifier invoiceIdentifier,
        Collection<String> publishedDocumentTypes) {
        if (publishedDocumentTypes == null || publishedDocumentTypes.isEmpty()) {
            return null;
        }
        List<IDocumentTypeIdentifier> identifiers = publishedDocumentTypes.stream()
            .map(PeppolService::parseDocumentTypeIdentifier)
            .filter(Objects::nonNull)
            .toList();
        for (IDocumentTypeIdentifier published : identifiers) {
            if (sameIdentifier(invoiceIdentifier, published)) {
                return new DocumentTypeMatch(identifierText(published), PeppolDocumentTypeMatchKind.EXACT,
                    predefinedDocumentType(invoiceIdentifier), predefinedDocumentType(published));
            }
        }

        // Wildcard matching is defined within the document identifier scheme;
        // never convert a sender's concrete busdox identifier into a different
        // scheme.  In particular, busdox-docid-qns registrations are exact
        // only.  The wildcard selector is applicable when the DDD-selected
        // sender scheme itself is peppol-doctype-wildcard.  Exact same-scheme
        // and same-value matches above take precedence even for that scheme;
        // the scheme does not by itself make a registration a wildcard.
        if (!isWildcardScheme(invoiceIdentifier)) {
            return null;
        }
        List<IDocumentTypeIdentifier> selectorSources = identifiers.stream()
            .filter(identifier -> invoiceIdentifier.getScheme().equals(identifier.getScheme()))
            .toList();
        if (selectorSources.isEmpty()) {
            return null;
        }
        CommonsArrayList<IDocumentTypeIdentifier> baseTypes = new CommonsArrayList<>(selectorSources);
        AtomicReference<IDocumentTypeIdentifier> selected = new AtomicReference<>();
        try {
            ESuccess success = PeppolWildcardSelector.findPeppolDoctypeWildcardMatch(
                baseTypes, invoiceIdentifier, selected::set);
            if (success != ESuccess.SUCCESS || selected.get() == null) {
                return null;
            }
        } catch (RuntimeException ignored) {
            // A non-generic or malformed published identifier cannot match the
            // Peppol wildcard grammar.
            return null;
        }
        IDocumentTypeIdentifier selectedIdentifier = selected.get();
        for (IDocumentTypeIdentifier published : selectorSources) {
            if (sameIdentifier(selectedIdentifier, published)) {
                return new DocumentTypeMatch(identifierText(published), PeppolDocumentTypeMatchKind.WILDCARD,
                    predefinedDocumentType(invoiceIdentifier), predefinedDocumentType(published));
            }
        }
        return null;
    }

    private static boolean sameIdentifier(String left, String right) {
        IDocumentTypeIdentifier leftIdentifier = parseDocumentTypeIdentifier(left);
        IDocumentTypeIdentifier rightIdentifier = parseDocumentTypeIdentifier(right);
        return leftIdentifier != null && rightIdentifier != null
            && sameIdentifier(leftIdentifier, rightIdentifier);
    }

    private static boolean sameIdentifier(IDocumentTypeIdentifier left, IDocumentTypeIdentifier right) {
        return left != null && right != null
            && left.getScheme().equals(right.getScheme())
            && left.getValue().equals(right.getValue());
    }

    private static IPeppolPredefinedDocumentTypeIdentifier predefinedDocumentType(
        IDocumentTypeIdentifier identifier) {
        return identifier == null ? null
            : PredefinedDocumentTypeIdentifierManager.getDocumentTypeIdentifierOfID(identifierText(identifier));
    }

    private static boolean isWildcardScheme(IDocumentTypeIdentifier identifier) {
        return identifier != null && "peppol-doctype-wildcard".equals(identifier.getScheme());
    }

    private static boolean isAbstract(IPeppolPredefinedDocumentTypeIdentifier definition) {
        return definition instanceof EPredefinedDocumentTypeIdentifier predefined && predefined.isAbstract();
    }

    private static List<String> allowedProcessIdentifiers(
        IPeppolPredefinedDocumentTypeIdentifier definition) {
        if (definition == null || definition.getAllProcessIDs() == null) {
            return List.of();
        }
        return definition.getAllProcessIDs().stream()
            .map(PeppolService::usableProcessIdentifier)
            .filter(Objects::nonNull)
            .distinct()
            .toList();
    }

    private static String usableProcessIdentifier(IProcessIdentifier processIdentifier) {
        if (processIdentifier == null) {
            return null;
        }
        String identifier = identifierText(processIdentifier);
        IPeppolPredefinedProcessIdentifier definition =
            PredefinedProcessIdentifierManager.getProcessIdentifierOfID(identifier);
        if (definition == null || definition.getState() == ECodeListItemState.REMOVED) {
            return null;
        }
        return identifier;
    }

    private static String definitionLifecycleNote(IPeppolPredefinedDocumentTypeIdentifier definition) {
        if (definition == null) {
            return "The matched document type has no bundled eDEC definition; allowed processes cannot be inferred. ";
        }
        if (definition.getState() == ECodeListItemState.DEPRECATED) {
            return "The matched document type is deprecated but remains usable for existing documents. ";
        }
        if (isAbstract(definition)) {
            return "The SMP registration is a Peppol Wildcard Scheme entry. ";
        }
        return "";
    }

    private record DocumentTypeMatch(String registration, PeppolDocumentTypeMatchKind kind,
        IPeppolPredefinedDocumentTypeIdentifier invoiceDefinition,
        IPeppolPredefinedDocumentTypeIdentifier registrationDefinition) {
        private IPeppolPredefinedDocumentTypeIdentifier processDefinition() {
            return invoiceDefinition;
        }
    }

    public PeppolParticipantId parseParticipantId(String input) {
        String identifier = input == null ? "" : input.trim();
        String metaSchemePrefix = PARTICIPANT_META_SCHEME + "::";
        if (identifier.regionMatches(true, 0, metaSchemePrefix, 0, metaSchemePrefix.length())) {
            identifier = identifier.substring(metaSchemePrefix.length()).trim();
        } else if (identifier.contains("::")) {
            throw new FacturxException(FacturxException.Code.PARTICIPANT_ID, "Use an ISO 6523 participant identifier such as 0225:123456789.");
        }

        int separator = identifier.indexOf(':');
        if (separator <= 0 || separator == identifier.length() - 1) {
            throw new FacturxException(FacturxException.Code.PARTICIPANT_SCHEME, "Enter the participant scheme and value, for example 0225:123456789.");
        }
        String scheme = identifier.substring(0, separator).trim();
        String value = identifier.substring(separator + 1).trim();
        IPeppolParticipantIdentifierScheme definition =
            PeppolParticipantIdentifierSchemeManager.getSchemeOfISO6523Code(scheme);
        if (definition == null || isRemoved(definition)) {
            throw new FacturxException(FacturxException.Code.INACTIVE_SCHEME, "Participant scheme " + scheme + " is not an active Peppol scheme.");
        }
        if (NON_REGISTRABLE_CODDEST.equals(scheme)) {
            throw new FacturxException(FacturxException.Code.INVALID_SCHEME, "Participant scheme " + scheme + " cannot be registered in Peppol SML/SMP.");
        }

        PeppolParticipantId participantId = new PeppolParticipantId(scheme, value);
        if (!PeppolIdentifierFactory.INSTANCE.isParticipantIdentifierValueValid(
            PARTICIPANT_META_SCHEME, participantId.displayValue())) {
            throw new FacturxException(FacturxException.Code.PARTICIPANT_FORMAT, "The participant value does not match the format required by scheme "
                + scheme + ".");
        }
        return participantId;
    }

    public Map<PeppolEnvironment, PeppolLookupResult> lookupBoth(PeppolParticipantId participantId) {
        EnumMap<PeppolEnvironment, PeppolLookupResult> results = new EnumMap<>(PeppolEnvironment.class);
        for (PeppolEnvironment environment : PeppolEnvironment.values()) {
            results.put(environment, lookup(participantId, environment));
        }
        return Map.copyOf(results);
    }

    /**
     * Query the Peppol network now. Results are never cached: every call is a
     * live lookup, so a registration change is visible on the next check.
     */
    public PeppolLookupResult lookup(PeppolParticipantId participantId, PeppolEnvironment environment) {
        Instant now = clock.instant();
        try {
            PeppolNetworkClient.NetworkResult network = networkClient.lookup(participantId, environment);
            return new PeppolLookupResult(
                environment,
                network.registered() ? PeppolStatus.REGISTERED : PeppolStatus.NOT_REGISTERED,
                network.billingCapability(),
                now,
                network.message(),
                network.discoveryDetails());
        } catch (Exception | LinkageError | ServiceConfigurationError e) {
            boolean interrupted = e instanceof InterruptedException;
            if (interrupted) {
                // Preserve cancellation for the desktop watchdog while still
                // returning the existing structured lookup-failure result.
                Thread.currentThread().interrupt();
            }
            return new PeppolLookupResult(
                environment,
                PeppolStatus.LOOKUP_FAILED,
                PeppolBillingCapability.UNKNOWN,
                now,
                readableMessage(e));
        }
    }

    /** Same as {@link #lookup}; kept because lookups are always live now. */
    public PeppolLookupResult refresh(PeppolParticipantId participantId, PeppolEnvironment environment) {
        return lookup(participantId, environment);
    }

    private static PeppolEndpointCandidate endpoint(Document document, PeppolParty party) {
        Element element = firstEndpoint(document, party);
        if (element == null) {
            return candidate(party, "", "", "", PeppolEndpointState.MISSING, null,
                "No Endpoint ID (electronic address) is declared in the invoice.");
        }

        String address = element.getTextContent() == null ? "" : element.getTextContent().trim();
        String scheme = element.getAttribute("schemeID").trim();
        if (address.isBlank()) {
            // An empty element is a missing address, not a participant ID: the invoice must still open,
            // so the user can fill it in.
            return candidate(party, "", scheme, "", PeppolEndpointState.MISSING, null,
                "The Endpoint ID (electronic address) in the invoice is empty.");
        }
        if (scheme.isBlank()) {
            return candidate(party, address, "", "", PeppolEndpointState.MISSING_SCHEME, null,
                "Endpoint ID has no schemeID, so its type cannot be determined.");
        }
        if (isEmailScheme(scheme)) {
            return candidate(party, address, scheme, "Email", PeppolEndpointState.EMAIL, null,
                "Endpoint ID is an email address, not a Peppol participant ID.");
        }

        IPeppolParticipantIdentifierScheme definition =
            PeppolParticipantIdentifierSchemeManager.getSchemeOfISO6523Code(scheme);
        if (definition == null || isRemoved(definition)) {
            return candidate(party, address, scheme, "", PeppolEndpointState.INVALID_SCHEME, null,
                "Endpoint ID uses scheme " + scheme + ", which Peppol does not list, so it cannot be looked up.");
        }
        if (NON_REGISTRABLE_CODDEST.equals(scheme)) {
            return candidate(party, address, scheme, definition.getSchemeName(),
                PeppolEndpointState.NON_REGISTRABLE, null,
                "This electronic-address scheme cannot be registered in Peppol SML/SMP.");
        }

        PeppolParticipantId participantId = new PeppolParticipantId(scheme, address);
        if (!PeppolIdentifierFactory.INSTANCE.isParticipantIdentifierValueValid(
            PARTICIPANT_META_SCHEME, participantId.displayValue())) {
            return candidate(party, address, scheme, definition.getSchemeName(),
                PeppolEndpointState.INVALID_VALUE, null,
                "Endpoint ID does not match the Peppol participant identifier format.");
        }
        return candidate(party, address, scheme, definition.getSchemeName(), PeppolEndpointState.ELIGIBLE,
            participantId, "Ready for Peppol lookup.");
    }

    private static Element firstEndpoint(Document document, PeppolParty party) {
        String ciiParty = party == PeppolParty.SELLER ? "SellerTradeParty" : "BuyerTradeParty";
        String ublParty = party == PeppolParty.SELLER ? "AccountingSupplierParty" : "AccountingCustomerParty";
        String expression = "(/*[local-name()='CrossIndustryInvoice' and namespace-uri()='" + CII_NS + "']"
            + "/*[local-name()='SupplyChainTradeTransaction' and namespace-uri()='" + CII_NS + "']"
            + "/*[local-name()='ApplicableHeaderTradeAgreement' and namespace-uri()='" + RAM_NS + "']"
            + "/*[local-name()='" + ciiParty + "' and namespace-uri()='" + RAM_NS + "']"
            + "/*[local-name()='URIUniversalCommunication' and namespace-uri()='" + RAM_NS + "']"
            + "/*[local-name()='URIID' and namespace-uri()='" + RAM_NS + "']"
            + " | /*[(local-name()='Invoice' and namespace-uri()='" + UBL_INVOICE_NS + "')"
            + " or (local-name()='CreditNote' and namespace-uri()='" + UBL_CREDIT_NOTE_NS + "')]"
            + "/*[local-name()='" + ublParty + "' and namespace-uri()='" + UBL_CAC_NS + "']"
            + "/*[local-name()='Party' and namespace-uri()='" + UBL_CAC_NS + "']"
            + "/*[local-name()='EndpointID' and namespace-uri()='" + UBL_CBC_NS + "'])[1]";
        try {
            return (Element) XPathFactory.newInstance().newXPath()
                .evaluate(expression, document, XPathConstants.NODE);
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isEmailScheme(String scheme) {
        return "EM".equalsIgnoreCase(scheme) || "EMAIL".equalsIgnoreCase(scheme)
            || "SMTP".equalsIgnoreCase(scheme);
    }

    private static boolean isRemoved(IPeppolParticipantIdentifierScheme scheme) {
        LocalDate removalDate = scheme.getRemovalDate();
        return removalDate != null && !removalDate.isAfter(LocalDate.now());
    }

    private static IDocumentTypeIdentifier parseDocumentTypeIdentifier(String identifier) {
        if (identifier == null) {
            return null;
        }
        int separator = identifier.indexOf("::");
        if (separator <= 0 || separator + 2 >= identifier.length()) {
            return null;
        }
        try {
            return PeppolIdentifierFactory.INSTANCE.createDocumentTypeIdentifier(
                identifier.substring(0, separator), identifier.substring(separator + 2));
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static String identifierText(IIdentifier identifier) {
        return identifier.getScheme() + "::" + identifier.getValue();
    }

    private static PeppolEndpointCandidate candidate(PeppolParty party, String address, String scheme,
        String schemeName, PeppolEndpointState state, PeppolParticipantId participantId, String message) {
        return new PeppolEndpointCandidate(party, address, scheme, schemeName, state, participantId, message);
    }

    private static String readableMessage(Throwable exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank()
            ? "Peppol lookup failed: " + exception.getClass().getSimpleName()
            : "Peppol lookup failed: " + message;
    }
}
