package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.desktop.CodeListCatalog.CodeList;
import com.facturxutils.desktop.CodeListCatalog.Detail;
import com.facturxutils.desktop.CodeListCatalog.Entry;
import com.facturxutils.desktop.CodeListCatalog.State;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class CodeListCatalogTest {
    private static final String BILLING = "urn:fdc:peppol.eu:2017:poacc:billing:01:1.0";

    private final Map<String, CodeList> lists = CodeListCatalog.load().stream()
        .collect(Collectors.toMap(CodeList::id, Function.identity()));

    @Test
    void readsTheFiveBundledListsWithTheirPublishedCounts() {
        assertEquals(List.of(CodeListCatalog.DOCUMENT_TYPES, CodeListCatalog.PARTICIPANT_SCHEMES,
            CodeListCatalog.PROCESSES, CodeListCatalog.TRANSPORT_PROFILES, CodeListCatalog.SPIS_USE_CASES),
            CodeListCatalog.load().stream().map(CodeList::id).toList());
        assertEquals(351, lists.get(CodeListCatalog.DOCUMENT_TYPES).entries().size());
        assertEquals(106, lists.get(CodeListCatalog.PARTICIPANT_SCHEMES).entries().size());
        assertEquals(126, lists.get(CodeListCatalog.PROCESSES).entries().size());
        assertEquals(5, lists.get(CodeListCatalog.TRANSPORT_PROFILES).entries().size());
        assertEquals(2, lists.get(CodeListCatalog.SPIS_USE_CASES).entries().size());
    }

    @Test
    void participantSchemeCarriesItsStructureAndValidationRules() {
        Entry siret = lists.get(CodeListCatalog.PARTICIPANT_SCHEMES).entries().stream()
            .filter(entry -> entry.code().equals("0009")).findFirst().orElseThrow();
        assertEquals("FR", siret.cell("country"));
        assertTrue(siret.details().stream().anyMatch(detail -> detail.label().equals(Messages.text("catalog.validation.rules"))));
        assertTrue(CodeListCatalog.matches(siret, "siret fr"));
        assertFalse(CodeListCatalog.matches(siret, "siret belgium"));
    }

    @Test
    void countryFilterNamesEveryCountryCode() {
        CodeList schemes = lists.get(CodeListCatalog.PARTICIPANT_SCHEMES);
        CodeListCatalog.Facet country = schemes.facets().getFirst();
        assertEquals("DE - " + CountryNames.name("DE"), CodeListCatalog.facetDisplay(country, "DE"));
        assertEquals("international", CodeListCatalog.facetDisplay(country, "international"));
        for (String code : schemes.facetValues(country)) {
            assertTrue(code.equals("international") || CountryNames.name(code) != null, "no name for " + code);
        }
        // Other filters show their values as they are.
        CodeList documents = lists.get(CodeListCatalog.DOCUMENT_TYPES);
        assertEquals("Invoice", CodeListCatalog.facetDisplay(documents.facets().getFirst(), "Invoice"));
        // The details name the country too, so a search by name finds the scheme.
        Entry geba = schemes.entries().stream().filter(entry -> entry.code().equals("0246")).findFirst().orElseThrow();
        assertEquals("DE", geba.cell("country"));
        assertTrue(CodeListCatalog.matches(geba, CountryNames.name("DE") + " geba"));
    }

    @Test
    void countryNamesCoverTheIsoList() {
        assertEquals("DE - " + CountryNames.name("DE"), CountryNames.label("DE"));
        assertEquals("ZZ", CountryNames.label("ZZ"));
        assertNull(CountryNames.label(null));
        assertTrue(CountryNames.size() >= 249);
        for (String code : java.util.Locale.getISOCountries(java.util.Locale.IsoCountryCode.PART1_ALPHA2)) {
            assertTrue(CountryNames.name(code) != null && !CountryNames.name(code).isBlank(), "no name for " + code);
        }
    }

    @Test
    void processesListTheDocumentTypesThatUseThemAndBack() {
        Entry billing = lists.get(CodeListCatalog.PROCESSES).entries().stream()
            .filter(entry -> entry.code().equals(BILLING)).findFirst().orElseThrow();
        Detail usedBy = billing.details().stream()
            .filter(detail -> detail.label().startsWith(Messages.text("catalog.used.by", "").strip())).findFirst().orElseThrow();
        assertFalse(usedBy.links().isEmpty());
        assertEquals(Integer.toString(usedBy.links().size()), billing.cell("used"));
        String documentValue = usedBy.links().getFirst().query();
        Entry documentType = lists.get(CodeListCatalog.DOCUMENT_TYPES).entries().stream()
            .filter(entry -> entry.code().equals(documentValue)).findFirst().orElseThrow();
        assertTrue(documentType.details().stream()
            .flatMap(detail -> detail.links().stream())
            .anyMatch(link -> link.listId().equals(CodeListCatalog.PROCESSES) && link.query().equals(BILLING)));
    }

    @Test
    void statesAndBlankDetailsAreNormalised() {
        for (CodeList list : CodeListCatalog.load()) {
            for (Entry entry : list.entries()) {
                assertEquals(entry.state().label(), entry.cell("state"), list.id() + " " + entry.code());
                assertTrue(entry.details().stream()
                    .allMatch(detail -> !detail.value().isBlank() || !detail.links().isEmpty()));
            }
        }
        assertTrue(lists.get(CodeListCatalog.TRANSPORT_PROFILES).entries().stream()
            .anyMatch(entry -> entry.state() == State.REMOVED));
        assertEquals(State.DEPRECATED, State.of("Deprecated"));
        List<Entry> documents = lists.get(CodeListCatalog.DOCUMENT_TYPES).entries();
        assertEquals(State.ACTIVE, documents.getFirst().state());
        assertEquals(State.REMOVED, documents.getLast().state());
    }

    @Test
    void facetFiltersNameEveryValueOnce() {
        CodeList documents = lists.get(CodeListCatalog.DOCUMENT_TYPES);
        List<String> categories = documents.facetValues(documents.facets().getFirst());
        assertTrue(categories.contains("Invoice"));
        assertEquals(categories.size(), categories.stream().distinct().count());
        assertEquals("All categories", CodeListsPage.allLabel("Category"));
        assertEquals("All countries", CodeListsPage.allLabel("Country"));
        assertEquals("All schemes", CodeListsPage.allLabel("Scheme"));
    }
}
