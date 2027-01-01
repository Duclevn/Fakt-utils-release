package com.facturxutils.core.internal;

import com.helger.diver.api.coord.DVRCoordinate;
import com.helger.phive.api.executorset.IValidationExecutorSet;
import com.helger.phive.api.executorset.ValidationExecutorSetRegistry;
import com.helger.phive.api.executorset.status.IValidationExecutorSetStatus;
import com.helger.phive.api.source.IValidationSource;
import com.helger.phive.ciusro.CIUS_ROValidation;
import com.helger.phive.ebinterface.EbInterfaceValidation;
import com.helger.phive.en16931.EN16931Validation;
import com.helger.phive.eracun.HReRacunValidation;
import com.helger.phive.fatturapa.FatturaPAValidation;
import com.helger.phive.france.FranceValidation;
import com.helger.phive.ksef.KSeFValidation;
import com.helger.phive.peppol.PeppolValidation;
import com.helger.phive.peppol.pint.PeppolValidationPintAE;
import com.helger.phive.serbia.SRBDTValidation;
import com.helger.phive.simplerinvoicing.SimplerInvoicingValidation;
import com.helger.phive.xml.source.IValidationSourceXML;
import com.helger.phive.xrechnung.XRechnungValidation;
import com.helger.phive.zugferd.ZugferdValidation;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Builds the phive validation registry and the catalog of the versions validation chooses from.
 *
 * <p>Validation runs the newest version of a rule set that is in force: by version order, the first
 * whose validity has started on the reference day ({@link #referenceDate()}). A newer release that
 * phive registers ahead of its start date (ZUGFeRD 2.6 / Factur-X 1.10 before 2027-01-04, say) is
 * therefore not the default until that day, but stays selectable. End dates and deprecation are
 * ignored: an expired version is still the newest one in force until its successor starts.
 *
 * <p>Constructing the registry loads every rule-set descriptor, which a process
 * that only needs a VESID label (the desktop window, for example) should not pay
 * for. The build therefore runs {@link #main} after compilation and stores the
 * catalog as a class-path resource; callers fall back to the registry when the
 * resource is missing, such as in an IDE run that skipped that build step.
 */
public final class VesRegistries {
    public static final String CATALOG_RESOURCE = "/com/facturxutils/core/ves-catalog.tsv";

    /** An ISO date (yyyy-MM-dd) that replaces today as the reference day; for tests. */
    public static final String REFERENCE_DATE_PROPERTY = "peppolutils.referenceDate";

    /** A version in the catalog and the day its validity starts, or null when phive names none. */
    public record CatalogEntry(String vesId, LocalDate validFrom) {
        boolean inForceOn(LocalDate day) {
            return validFrom == null || !validFrom.isAfter(day);
        }
    }

    private static final Set<String> UBL_INVOICES = Set.of("ubl-invoice", "ubl-creditnote");

    /**
     * The national rule sets the app uses, by group: the invoices of the Netherlands, Romania, Croatia, Serbia, the
     * United Arab Emirates (Peppol PINT AE) and Italy (FatturaPA).
     */
    private static final Map<String, Set<String>> NATIONAL = Map.of(
        "org.simplerinvoicing", Set.of("invoice", "creditnote", "nlcius-cii"),
        "ro.gov.mfinante.cius-ro", UBL_INVOICES,
        "hr.gov.porezna.eracun", UBL_INVOICES,
        "rs.gov.mfin.srbdt", UBL_INVOICES,
        FatturaPAValidation.GROUP_ID, Set.of("invoice"),
        PeppolValidationPintAE.GROUP_ID,
        Set.of("invoice", "creditnote", "invoice-self-billing", "creditnote-self-billing"));

    /**
     * First days in force that the publisher states and phive registers no date for. Without one, a release
     * registered ahead of its start would be the default at once.
     * Dutch release of 2026-11-27: https://github.com/peppolautoriteit-nl/validation/releases
     * FatturaPA schema 1.2.4: https://www.agenziaentrate.gov.it/portale/specifiche-tecniche-versione-1.10-utilizzabili-dall-11-gennaio-2027
     */
    private static final Map<String, LocalDate> PUBLISHED_START = Map.of(
        "org.simplerinvoicing:invoice:2.0.3-14", LocalDate.of(2027, 2, 22),
        "org.simplerinvoicing:creditnote:2.0.3-14", LocalDate.of(2027, 2, 22),
        "org.simplerinvoicing:nlcius-cii:1.0.3-14", LocalDate.of(2027, 2, 22),
        "it.fatturapa:invoice:1.2.4", LocalDate.of(2027, 1, 11));

    /** The formats whose version the document names, so that there is nothing to choose. */
    private static final Set<String> ONE_SET_PER_VERSION = Set.of(EbInterfaceValidation.GROUP_ID, KSeFValidation.GROUP_ID);

    private VesRegistries() {
    }

    public static ValidationExecutorSetRegistry<IValidationSourceXML> create() {
        ValidationExecutorSetRegistry<IValidationSourceXML> registry = createUnfiltered();
        // The national modules also bring orders, e-reporting and older formats, which the app does not handle.
        for (IValidationExecutorSet<IValidationSourceXML> vesSet : registry.getAll()) {
            Set<String> used = NATIONAL.get(vesSet.getID().getGroupID());
            if (used != null && !used.contains(vesSet.getID().getArtifactID())) {
                registry.unregisterValidationExecutorSet(vesSet.getID());
            }
            // ebInterface before 4.3, which the Austrian public sector no longer takes, and the first KSeF structure.
            if (ONE_SET_PER_VERSION.contains(vesSet.getID().getGroupID()) && vesSet.getStatus().isDeprecated()) {
                registry.unregisterValidationExecutorSet(vesSet.getID());
            }
        }
        return registry;
    }

    /** Every rule set of the bundled phive modules, including those {@link #create()} leaves out. */
    public static ValidationExecutorSetRegistry<IValidationSourceXML> createUnfiltered() {
        ValidationExecutorSetRegistry<IValidationSourceXML> registry = new ValidationExecutorSetRegistry<>();
        EN16931Validation.initEN16931(registry);
        ZugferdValidation.initZugferd(registry);
        XRechnungValidation.initXRechnung(registry);
        FranceValidation.initFrance(registry);
        PeppolValidation.initStandard(registry);
        SimplerInvoicingValidation.initSimplerInvoicing(registry);
        CIUS_ROValidation.initCIUS_RO(registry);
        HReRacunValidation.init(registry);
        SRBDTValidation.initSRBDT(registry);
        PeppolValidationPintAE.init(registry);
        EbInterfaceValidation.initEbInterface(registry);
        FatturaPAValidation.initFatturaPA(registry);
        KSeFValidation.initKSeF(registry);
        return registry;
    }

    /** Whether {@code groupId} holds one of the national rule sets, which offer only {@link #offered} versions. */
    public static boolean isNational(String groupId) {
        return NATIONAL.containsKey(groupId);
    }

    /**
     * The day rule sets are chosen for, in the local time zone: today, unless the system property
     * {@value #REFERENCE_DATE_PROPERTY} holds a valid ISO date.
     */
    public static LocalDate referenceDate() {
        String value = System.getProperty(REFERENCE_DATE_PROPERTY, "").strip();
        if (!value.isEmpty()) {
            try {
                return LocalDate.parse(value);
            } catch (DateTimeParseException ignored) {
                // An unreadable value is no reason to validate against the wrong day: use today.
            }
        }
        return LocalDate.now();
    }

    /** The day the validity of {@code vesSet} starts, or null when neither phive nor its publisher names one. */
    public static LocalDate validFrom(IValidationExecutorSet<?> vesSet) {
        IValidationExecutorSetStatus status = vesSet.getStatus();
        return status == null || !status.hasValidFrom()
            ? PUBLISHED_START.get(vesSet.getID().getAsSingleID()) : status.getValidFrom().toLocalDate();
    }

    /** Every registered version of a rule set, newest first by version order. */
    public static <S extends IValidationSource> List<IValidationExecutorSet<S>> versions(
        ValidationExecutorSetRegistry<S> registry, String groupId, String artifactId) {

        List<IValidationExecutorSet<S>> versions = new ArrayList<>(registry.findAll(
            vesSet -> vesSet.getID().getGroupID().equals(groupId)
                && vesSet.getID().getArtifactID().equals(artifactId)));
        versions.sort(Comparator.comparing((IValidationExecutorSet<S> vesSet) -> vesSet.getID().getVersionObj())
            .reversed());
        return versions;
    }

    /**
     * The newest of {@code newestFirst} in force on {@code day}; the oldest when none is (phive
     * registered nothing in force yet, which validation still has to run something for).
     */
    public static <T extends IValidationExecutorSet<?>> T inForce(List<T> newestFirst, LocalDate day) {
        for (T vesSet : newestFirst) {
            if (new CatalogEntry("", validFrom(vesSet)).inForceOn(day)) {
                return vesSet;
            }
        }
        return newestFirst.isEmpty() ? null : newestFirst.getLast();
    }

    /**
     * The versions of a national rule set to choose from on {@code day}, newest first: those not yet in force,
     * the one in force and the one before it.
     */
    public static <T extends IValidationExecutorSet<?>> List<T> offered(List<T> newestFirst, LocalDate day) {
        T current = inForce(newestFirst, day);
        return current == null ? List.of()
            : List.copyOf(newestFirst.subList(0, Math.min(newestFirst.indexOf(current) + 2, newestFirst.size())));
    }

    /**
     * For every registered group and artifact, keyed by {@link #catalogKey}: its versions from the
     * newest down to the newest one in force on {@code day}. Any later day chooses among these.
     */
    public static SortedMap<String, List<CatalogEntry>> catalogEntries(
        ValidationExecutorSetRegistry<IValidationSourceXML> registry, LocalDate day) {

        SortedMap<String, List<CatalogEntry>> catalog = new TreeMap<>();
        for (IValidationExecutorSet<IValidationSourceXML> vesSet : registry.getAll()) {
            DVRCoordinate id = vesSet.getID();
            catalog.computeIfAbsent(catalogKey(id.getGroupID(), id.getArtifactID()), key -> {
                List<CatalogEntry> entries = new ArrayList<>();
                for (IValidationExecutorSet<IValidationSourceXML> version
                    : versions(registry, id.getGroupID(), id.getArtifactID())) {
                    CatalogEntry entry = new CatalogEntry(version.getID().getAsSingleID(), validFrom(version));
                    entries.add(entry);
                    if (entry.inForceOn(day)) {
                        break;
                    }
                }
                return List.copyOf(entries);
            });
        }
        return catalog;
    }

    /** The VESID of {@code entries} (newest first) that validation runs on {@code day}. */
    public static String inForceVesId(List<CatalogEntry> entries, LocalDate day) {
        for (CatalogEntry entry : entries) {
            if (entry.inForceOn(day)) {
                return entry.vesId();
            }
        }
        return entries.isEmpty() ? "" : entries.getLast().vesId();
    }

    public static String catalogKey(String groupId, String artifactId) {
        return groupId + '\t' + artifactId;
    }

    /** Reads the generated catalog, or returns empty when the build did not produce it. */
    public static Optional<Map<String, List<CatalogEntry>>> readCatalog() {
        try (InputStream input = VesRegistries.class.getResourceAsStream(CATALOG_RESOURCE)) {
            if (input == null) {
                return Optional.empty();
            }
            Map<String, List<CatalogEntry>> catalog = new TreeMap<>();
            BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8));
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                String[] fields = line.split("\t", -1);
                if (fields.length != 4) {
                    return Optional.empty();
                }
                LocalDate validFrom = fields[3].isEmpty() ? null : LocalDate.parse(fields[3]);
                catalog.computeIfAbsent(catalogKey(fields[0], fields[1]), key -> new ArrayList<>())
                    .add(new CatalogEntry(fields[2], validFrom));
            }
            Map<String, List<CatalogEntry>> copy = new TreeMap<>();
            catalog.forEach((key, entries) -> copy.put(key, List.copyOf(entries)));
            return copy.isEmpty() ? Optional.empty() : Optional.of(Map.copyOf(copy));
        } catch (IOException | DateTimeParseException e) {
            return Optional.empty();
        }
    }

    /** Build step: writes the catalog to the path given as the only argument. */
    public static void main(String[] args) throws IOException {
        if (args.length != 1) {
            throw new IllegalArgumentException("Usage: VesRegistries <catalog output path>");
        }
        StringBuilder catalog = new StringBuilder(
            "# Generated at build time from the phive registry; do not edit.\n"
                + "# group, artifact, VESID, first day in force; newest first, down to the newest in force at build time.\n");
        catalogEntries(create(), LocalDate.now()).forEach((key, entries) -> entries.forEach(entry ->
            catalog.append(key).append('\t').append(entry.vesId()).append('\t')
                .append(entry.validFrom() == null ? "" : entry.validFrom().toString()).append('\n')));
        Path output = Path.of(args[0]);
        Files.createDirectories(output.toAbsolutePath().getParent());
        Files.writeString(output, catalog, StandardCharsets.UTF_8);
    }
}
