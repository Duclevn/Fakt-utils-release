package com.facturxutils.core;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Set;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification;

/**
 * The PDF object-model and string helpers that the PDF inspection, container and repair
 * support classes all need: signature detection, Factur-X attachment names, COS casts and
 * the guideline-to-profile key. One copy, so the three cannot drift apart.
 */
final class FacturxPdfSupport {
    private static final COSName UF = COSName.getPDFName("UF");

    private FacturxPdfSupport() {
    }

    // -- COS access -------------------------------------------------------------------------

    static COSArray asArray(COSBase base) {
        COSBase object = base instanceof COSObject cosObject ? cosObject.getObject() : base;
        return object instanceof COSArray array ? array : null;
    }

    static COSDictionary asDictionary(COSBase base) {
        COSBase object = base instanceof COSObject cosObject ? cosObject.getObject() : base;
        return object instanceof COSDictionary dictionary ? dictionary : null;
    }

    static boolean isName(COSBase value, String expected) {
        COSBase unwrapped = value instanceof COSObject object ? object.getObject() : value;
        return unwrapped instanceof COSName name && expected.equals(name.getName());
    }

    // -- digital signatures -----------------------------------------------------------------

    /** Whether the document has a signature field, a signature annotation or signature permissions. */
    static boolean hasDigitalSignature(PDDocument document) {
        COSDictionary catalog = document.getDocumentCatalog().getCOSObject();
        COSDictionary acroForm = asDictionary(catalog.getDictionaryObject(COSName.getPDFName("AcroForm")));
        if (acroForm != null) {
            Set<COSDictionary> signatures = Collections.newSetFromMap(new IdentityHashMap<>());
            collectSignatureFields(
                acroForm.getDictionaryObject(COSName.getPDFName("Fields")),
                signatures,
                Collections.newSetFromMap(new IdentityHashMap<>()));
            if (!signatures.isEmpty()) {
                return true;
            }
        }

        for (PDPage page : document.getPages()) {
            COSArray annotations = asArray(
                page.getCOSObject().getDictionaryObject(COSName.getPDFName("Annots")));
            if (annotations != null) {
                for (COSBase item : annotations) {
                    if (isSignatureField(asDictionary(item))) {
                        return true;
                    }
                }
            }
        }

        COSDictionary permissions = asDictionary(catalog.getDictionaryObject(COSName.getPDFName("Perms")));
        return permissions != null
            && (permissions.getDictionaryObject(COSName.getPDFName("DocMDP")) != null
                || permissions.getDictionaryObject(COSName.getPDFName("UR")) != null
                || permissions.getDictionaryObject(COSName.getPDFName("UR3")) != null);
    }

    static void collectSignatureFields(
        COSBase fieldBase,
        Set<COSDictionary> signatures,
        Set<COSDictionary> visited) {

        COSArray fields = asArray(fieldBase);
        if (fields != null) {
            for (COSBase fieldItem : fields) {
                collectSignatureFields(fieldItem, signatures, visited);
            }
            return;
        }

        COSDictionary field = asDictionary(fieldBase);
        if (field == null || !visited.add(field)) {
            return;
        }
        if (isSignatureField(field)) {
            signatures.add(field);
            return;
        }
        COSArray kids = asArray(field.getDictionaryObject(COSName.getPDFName("Kids")));
        if (kids != null) {
            for (COSBase kid : kids) {
                collectSignatureFields(kid, signatures, visited);
            }
        }
    }

    static boolean isSignatureField(COSDictionary field) {
        if (field == null) {
            return false;
        }
        COSBase fieldType = field.getDictionaryObject(COSName.getPDFName("FT"));
        if (isName(fieldType, "Sig")) {
            return true;
        }
        COSDictionary value = asDictionary(field.getDictionaryObject(COSName.getPDFName("V")));
        return value != null && isName(value.getDictionaryObject(COSName.getPDFName("Type")), "Sig");
    }

    // -- Factur-X attachments ---------------------------------------------------------------

    static boolean isFacturxFileSpecification(COSBase item) {
        COSDictionary fileSpec = asDictionary(item);
        return fileSpec != null && isFacturxFileSpecification(fileSpec);
    }

    static boolean isFacturxFileSpecification(COSDictionary fileSpec) {
        return isFacturxFilename(firstNonBlank(fileSpec.getString(COSName.F), fileSpec.getString(UF)));
    }

    static boolean isFacturxFileSpecification(String treeName, PDComplexFileSpecification fileSpec) {
        String filename = firstNonBlank(fileSpec.getFilename(), fileSpec.getFileUnicode(), treeName);
        return isFacturxFilename(filename);
    }

    static boolean isFacturxFilename(String filename) {
        return switch (safe(filename).toLowerCase(Locale.ROOT)) {
            case "factur-x.xml", "zugferd-invoice.xml", "xrechnung.xml" -> true;
            default -> false;
        };
    }

    // -- strings ----------------------------------------------------------------------------

    static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    static String safe(String value) {
        return value == null ? "" : value;
    }

    /**
     * The /AFRelationship the invoice XML of a profile needs, in France and in Germany alike
     * (BR-HYBRID-11, fatal from ZUGFeRD 2.6 / Factur-X 1.10): Data for MINIMUM and BASIC WL,
     * Alternative for every other profile.
     */
    static String invoiceXmlRelationship(String profileKey) {
        return "minimum".equals(profileKey) || "basicwl".equals(profileKey) ? "Data" : "Alternative";
    }

    /** The Factur-X profile key named by a guideline identifier or conformance level, or "". */
    static String profileKeyFromGuideline(String guideline) {
        String value = safe(guideline).toLowerCase(Locale.ROOT);
        if (value.contains("xrechnung")) {
            return "xrechnung";
        }
        if (value.contains("minimum")) {
            return "minimum";
        }
        if (value.contains("basicwl") || value.contains("basic-wl") || value.contains("basic wl")) {
            return "basicwl";
        }
        if (value.contains("basic")) {
            return "basic";
        }
        if (value.contains("extended")) {
            return "extended";
        }
        if (value.contains("en16931") || value.contains("en 16931") || value.contains("comfort")) {
            return "en16931";
        }
        return "";
    }
}
