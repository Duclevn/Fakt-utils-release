package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class XmlLocationFinderTest {
    private static final String CII = """
        <?xml version="1.0" encoding="UTF-8"?>
        <!-- <rsm:Fake> in a comment -->
        <rsm:CrossIndustryInvoice xmlns:rsm="urn:rsm" xmlns:ram="urn:ram">
          <rsm:ExchangedDocument>
            <ram:ID>INV-1</ram:ID>
          </rsm:ExchangedDocument>
          <rsm:SupplyChainTradeTransaction>
            <ram:IncludedSupplyChainTradeLineItem><ram:Note attr="a>b"/></ram:IncludedSupplyChainTradeLineItem>
            <ram:IncludedSupplyChainTradeLineItem><ram:Note>second</ram:Note></ram:IncludedSupplyChainTradeLineItem>
          </rsm:SupplyChainTradeTransaction>
        </rsm:CrossIndustryInvoice>
        """;

    private static String tagAt(String xml, XmlLocationFinder.Match match) {
        return xml.substring(match.start(), match.end());
    }

    @Test
    void locatesAnAttributeInsideItsStartTagOnly() {
        String xml = "<cac:Party>\n  <cbc:EndpointID schemeID=\"ANON\" other='x'>a@b</cbc:EndpointID>\n</cac:Party>";
        Optional<XmlLocationFinder.Match> tag = XmlLocationFinder.locate(xml, "/cac:Party/cbc:EndpointID");

        Optional<XmlLocationFinder.Match> attribute = XmlLocationFinder.locateAttribute(xml, tag.orElseThrow(), "schemeID");

        assertEquals("schemeID=\"ANON\"", tagAt(xml, attribute.orElseThrow()));
        assertEquals("other='x'", tagAt(xml, XmlLocationFinder.locateAttribute(xml, tag.get(), "other").orElseThrow()));
        assertTrue(XmlLocationFinder.locateAttribute(xml, tag.get(), "missing").isEmpty());
    }

    @Test
    void locatesAnElementByPrefixedPath() {
        Optional<XmlLocationFinder.Match> match = XmlLocationFinder.locate(
            CII, "/rsm:CrossIndustryInvoice/rsm:ExchangedDocument/ram:ID");

        assertTrue(match.isPresent());
        assertEquals("<ram:ID>", tagAt(CII, match.get()));
    }

    @Test
    void usesTheSiblingPositionPredicate() {
        Optional<XmlLocationFinder.Match> second = XmlLocationFinder.locate(CII,
            "/rsm:CrossIndustryInvoice[1]/rsm:SupplyChainTradeTransaction[1]"
                + "/ram:IncludedSupplyChainTradeLineItem[2]/ram:Note[1]");

        assertTrue(second.isPresent());
        assertEquals("<ram:Note>", tagAt(CII, second.get()));
        assertTrue(second.get().start() > CII.indexOf("second") - 20);
    }

    @Test
    void countsSelfClosingSiblingsAndIgnoresMarkupInsideCommentsAndAttributes() {
        Optional<XmlLocationFinder.Match> first = XmlLocationFinder.locate(CII,
            "/rsm:CrossIndustryInvoice/rsm:SupplyChainTradeTransaction"
                + "/ram:IncludedSupplyChainTradeLineItem[1]/ram:Note");

        assertTrue(first.isPresent());
        assertEquals("<ram:Note attr=\"a>b\"/>", tagAt(CII, first.get()));
        assertFalse(XmlLocationFinder.locate(CII, "/rsm:Fake").isPresent());
    }

    @Test
    void ignoresNamespacePrefixesAndNamespaceUriPredicates() {
        Optional<XmlLocationFinder.Match> match = XmlLocationFinder.locate(CII,
            "/*:CrossIndustryInvoice[namespace-uri()='http://example.com/a/b'][1]"
                + "/*:ExchangedDocument[namespace-uri()='urn:rsm']/*:ID");

        assertTrue(match.isPresent());
        assertEquals("<ram:ID>", tagAt(CII, match.get()));
    }

    @Test
    void reportsNothingForUnknownPathsAndNonXPathLocations() {
        assertFalse(XmlLocationFinder.locate(CII, "/rsm:CrossIndustryInvoice/ram:Missing").isPresent());
        assertFalse(XmlLocationFinder.locate(CII, "edited.xml").isPresent());
        assertFalse(XmlLocationFinder.locate(CII, "").isPresent());
        assertFalse(XmlLocationFinder.locate("", "/a").isPresent());
        assertFalse(XmlLocationFinder.isXPath("invoice.xml"));
        assertTrue(XmlLocationFinder.isXPath("/rsm:CrossIndustryInvoice/ram:ID[2]"));
    }

    @Test
    void acceptsAnEmptyPrefixForTheDefaultNamespace() {
        // phive reports a UBL element of the default namespace with an empty prefix: /:Invoice[1].
        String ubl = """
            <Invoice xmlns="urn:oasis:names:specification:ubl:schema:xsd:Invoice-2"
                     xmlns:cac="urn:cac" xmlns:cbc="urn:cbc">
              <cbc:ID>INV-1</cbc:ID>
              <cac:TaxTotal>
                <cac:TaxSubtotal><cbc:TaxAmount>1</cbc:TaxAmount></cac:TaxSubtotal>
                <cac:TaxSubtotal><cbc:TaxAmount>2</cbc:TaxAmount></cac:TaxSubtotal>
              </cac:TaxTotal>
            </Invoice>
            """;
        String location = "/:Invoice[1]/cac:TaxTotal[1]/cac:TaxSubtotal[2]";

        assertTrue(XmlLocationFinder.isXPath(location));
        Optional<XmlLocationFinder.Match> match = XmlLocationFinder.locate(ubl, location);
        assertTrue(match.isPresent());
        assertEquals("<cac:TaxSubtotal>", tagAt(ubl, match.get()));
        assertTrue(match.get().start() > ubl.indexOf(">1<"));
        assertEquals("TaxTotal / TaxSubtotal", ValidationUiPresentation.shortPath(location));
    }

    @Test
    void theIndexFindsWhatASingleScanFinds() {
        String malformed = "<a><b/><b><c>1</c></b></x></a><a><b x='>'/><!-- <b> --><b><![CDATA[<b>]]></b></a><d";
        String[] paths = {
            "/rsm:CrossIndustryInvoice", "/rsm:CrossIndustryInvoice[1]/rsm:ExchangedDocument/ram:ID",
            "/rsm:CrossIndustryInvoice/rsm:SupplyChainTradeTransaction/ram:IncludedSupplyChainTradeLineItem[1]/ram:Note",
            "/rsm:CrossIndustryInvoice/rsm:SupplyChainTradeTransaction/ram:IncludedSupplyChainTradeLineItem[2]/ram:Note[1]",
            "/rsm:CrossIndustryInvoice/rsm:SupplyChainTradeTransaction/ram:IncludedSupplyChainTradeLineItem[3]",
            "/rsm:CrossIndustryInvoice/rsm:SupplyChainTradeTransaction/ram:IncludedSupplyChainTradeLineItem[0]",
            "/*:CrossIndustryInvoice[namespace-uri()='urn:x'][1]/*:ExchangedDocument/*:ID/@schemeID",
            "/rsm:Fake", "/a", "/a[2]", "/a/b", "/a/b[2]", "/a/b[2]/c", "/a[1]/b[1]/c", "/a[2]/b[1]", "/a[2]/b[2]",
            "/a[2]/b[3]", "/a/x", "/d", "not a path", "/a//b",
        };
        for (String xml : new String[] {CII, malformed, ""}) {
            XmlLocationFinder.Index index = XmlLocationFinder.Index.of(xml);
            for (String path : paths) {
                assertEquals(XmlLocationFinder.locate(xml, path), index.locate(path), path);
            }
        }
    }
}
