package com.facturxutils.core;

import static com.facturxutils.core.FacturxPdfSupport.*;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSNumber;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.cos.COSString;
import org.apache.pdfbox.contentstream.PDContentStream;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.pdfparser.PDFStreamParser;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDNameTreeNode;
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification;
import org.apache.pdfbox.pdmodel.font.FontMapper;
import org.apache.pdfbox.pdmodel.font.FontMapping;
import org.apache.pdfbox.pdmodel.font.FontMappers;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDFontDescriptor;
import org.apache.pdfbox.pdmodel.font.PDSimpleFont;
import org.apache.pdfbox.pdmodel.font.PDTrueTypeFont;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.font.encoding.Encoding;
import org.apache.pdfbox.pdmodel.font.encoding.WinAnsiEncoding;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.PDFontSetting;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;


final class FacturxPdfRepairSupport {

    private static final COSName AF = COSName.getPDFName("AF");
    static void sanitizePdfForReembedding(PDDocument document) throws IOException {
        removeFacturxAttachmentReferences(document);
        removeEmptyAcroForm(document);
        Map<COSDictionary, Set<Integer>> usedFontCodes = new IdentityHashMap<>();
        boolean usageScanComplete = collectUsedFontCodes(document, usedFontCodes);
        Map<COSDictionary, PDFont> replacements = new IdentityHashMap<>();
        Set<COSDictionary> visitedForms = Collections.newSetFromMap(new IdentityHashMap<>());
        for (PDPage page : document.getPages()) {
            repairPdfResources(
                document,
                page.getResources(),
                replacements,
                visitedForms,
                usedFontCodes,
                usageScanComplete);
        }
    }

    /**
     * Collects the single-byte character codes actually sent to each simple
     * font. A resource can be shared by pages or forms, so the map is keyed by
     * the underlying font dictionary rather than a PDFBox wrapper instance.
     */
    private static boolean collectUsedFontCodes(
        PDDocument document,
        Map<COSDictionary, Set<Integer>> usedFontCodes) {

        Map<COSDictionary, Set<COSDictionary>> activeFormContexts = new IdentityHashMap<>();
        Map<COSDictionary, Set<COSDictionary>> completedFormContexts = new IdentityHashMap<>();
        boolean complete = true;
        for (PDPage page : document.getPages()) {
            if (!collectUsedFontCodes(
                page,
                page.getResources(),
                usedFontCodes,
                null,
                activeFormContexts,
                completedFormContexts)) {
                complete = false;
            }
        }
        return complete;
    }

    private static boolean collectUsedFontCodes(
        PDContentStream contentStream,
        PDResources resources,
        Map<COSDictionary, Set<Integer>> usedFontCodes,
        PDFont inheritedFont,
        Map<COSDictionary, Set<COSDictionary>> activeFormContexts,
        Map<COSDictionary, Set<COSDictionary>> completedFormContexts) {

        if (contentStream == null) {
            return true;
        }

        List<Object> tokens;
        try {
            PDFStreamParser parser = new PDFStreamParser(contentStream);
            try {
                tokens = parser.parse();
            } finally {
                parser.close();
            }
        } catch (Exception ignored) {
            // Without a complete content-stream parse there is no proof that
            // changing an encoding preserves every used character.
            return false;
        }

        List<COSBase> operands = new ArrayList<>();
        PDFont currentFont = inheritedFont;
        List<PDFont> fontStack = new ArrayList<>();
        boolean complete = true;
        for (Object token : tokens) {
            if (!(token instanceof Operator operator)) {
                if (token instanceof COSBase base) {
                    operands.add(unwrapCosObject(base));
                } else {
                    complete = false;
                }
                continue;
            }

            String operatorName = operator.getName();
            switch (operatorName) {
                case "Tf" -> {
                    currentFont = null;
                    if (operands.size() < 2 || resources == null) {
                        complete = false;
                    } else {
                        COSBase fontNameBase = operands.get(operands.size() - 2);
                        if (fontNameBase instanceof COSName fontName) {
                            try {
                                currentFont = resources.getFont(fontName);
                            } catch (Exception ignored) {
                                complete = false;
                            }
                        } else {
                            complete = false;
                        }
                    }
                }
                case "Tj", "'", "\"" -> {
                    if (operands.isEmpty()
                        || !collectTextCodes(
                            operands.get(operands.size() - 1), currentFont, usedFontCodes)) {
                        complete = false;
                    }
                }
                case "TJ" -> {
                    if (operands.isEmpty()
                        || !collectTextCodes(
                            operands.get(operands.size() - 1), currentFont, usedFontCodes)) {
                        complete = false;
                    }
                }
                case "q" -> fontStack.add(currentFont);
                case "Q" -> {
                    if (fontStack.isEmpty()) {
                        complete = false;
                    } else {
                        currentFont = fontStack.remove(fontStack.size() - 1);
                    }
                }
                case "gs" -> {
                    if (operands.isEmpty() || resources == null) {
                        complete = false;
                    } else {
                        COSBase graphicsStateNameBase = operands.get(operands.size() - 1);
                        if (graphicsStateNameBase instanceof COSName graphicsStateName) {
                            try {
                                PDExtendedGraphicsState graphicsState =
                                    resources.getExtGState(graphicsStateName);
                                if (graphicsState == null) {
                                    complete = false;
                                } else {
                                    PDFontSetting fontSetting = graphicsState.getFontSetting();
                                    if (fontSetting != null) {
                                        PDFont graphicsFont = fontSetting.getFont();
                                        if (graphicsFont == null) {
                                            complete = false;
                                        } else {
                                            currentFont = graphicsFont;
                                        }
                                    } else if (graphicsState.getCOSObject()
                                        .getItem(COSName.FONT) != null) {
                                        // A present but unreadable /Font entry
                                        // makes the active text font unknown.
                                        complete = false;
                                    }
                                }
                            } catch (Exception ignored) {
                                complete = false;
                            }
                        } else {
                            complete = false;
                        }
                    }
                }
                case "Do" -> {
                    if (operands.isEmpty() || resources == null) {
                        complete = false;
                    } else {
                        COSBase xObjectNameBase = operands.get(operands.size() - 1);
                        if (xObjectNameBase instanceof COSName xObjectName) {
                            try {
                                PDXObject xObject = resources.getXObject(xObjectName);
                                if (xObject instanceof PDFormXObject form
                                    && !collectFormUsedFontCodes(
                                        form,
                                        usedFontCodes,
                                        currentFont,
                                        activeFormContexts,
                                        completedFormContexts)) {
                                    complete = false;
                                }
                            } catch (Exception ignored) {
                                complete = false;
                            }
                        } else {
                            complete = false;
                        }
                    }
                }
                default -> {
                    // Other operators do not consume text-font character
                    // codes. Their operands are discarded below.
                }
            }
            operands.clear();
        }
        if (!fontStack.isEmpty()) {
            // An unbalanced graphics-state save/restore leaves the active
            // font uncertain. Do not normalize any font on incomplete proof.
            complete = false;
        }
        return complete;
    }

    private static boolean collectFormUsedFontCodes(
        PDFormXObject form,
        Map<COSDictionary, Set<Integer>> usedFontCodes,
        PDFont inheritedFont,
        Map<COSDictionary, Set<COSDictionary>> activeFormContexts,
        Map<COSDictionary, Set<COSDictionary>> completedFormContexts) {

        COSDictionary formDictionary = form.getCOSObject();
        COSDictionary inheritedFontDictionary = inheritedFont == null
            ? null
            : inheritedFont.getCOSObject();
        if (containsFormFontContext(
            completedFormContexts,
            formDictionary,
            inheritedFontDictionary)) {
            return true;
        }
        if (containsFormFontContext(
            activeFormContexts,
            formDictionary,
            inheritedFontDictionary)) {
            // The same form/font context is already on the recursion path.
            // Re-entering it cannot prove a finite new state; fail closed.
            return false;
        }
        addFormFontContext(activeFormContexts, formDictionary, inheritedFontDictionary);
        boolean complete;
        try {
            complete = collectUsedFontCodes(
                form,
                form.getResources(),
                usedFontCodes,
                inheritedFont,
                activeFormContexts,
                completedFormContexts);
        } finally {
            removeFormFontContext(activeFormContexts, formDictionary, inheritedFontDictionary);
        }
        if (complete) {
            addFormFontContext(completedFormContexts, formDictionary, inheritedFontDictionary);
        }
        return complete;
    }

    private static boolean containsFormFontContext(
        Map<COSDictionary, Set<COSDictionary>> contexts,
        COSDictionary formDictionary,
        COSDictionary fontDictionary) {

        Set<COSDictionary> fonts = contexts.get(formDictionary);
        return fonts != null && fonts.contains(fontDictionary);
    }

    private static void addFormFontContext(
        Map<COSDictionary, Set<COSDictionary>> contexts,
        COSDictionary formDictionary,
        COSDictionary fontDictionary) {

        contexts.computeIfAbsent(
            formDictionary,
            ignored -> Collections.newSetFromMap(new IdentityHashMap<>()))
            .add(fontDictionary);
    }

    private static void removeFormFontContext(
        Map<COSDictionary, Set<COSDictionary>> contexts,
        COSDictionary formDictionary,
        COSDictionary fontDictionary) {

        Set<COSDictionary> fonts = contexts.get(formDictionary);
        if (fonts == null) {
            return;
        }
        fonts.remove(fontDictionary);
        if (fonts.isEmpty()) {
            contexts.remove(formDictionary);
        }
    }

    private static boolean collectTextCodes(
        COSBase textBase,
        PDFont currentFont,
        Map<COSDictionary, Set<Integer>> usedFontCodes) {

        if (currentFont == null) {
            return false;
        }
        if (!(currentFont instanceof PDSimpleFont simple)) {
            return textBase instanceof COSString || textBase instanceof COSArray;
        }

        COSBase unwrapped = unwrapCosObject(textBase);
        Set<Integer> codes = usedFontCodes.computeIfAbsent(
            simple.getCOSObject(), ignored -> new HashSet<>());
        if (unwrapped instanceof COSString text) {
            for (byte value : text.getBytes()) {
                codes.add(value & 0xff);
            }
            return true;
        }
        if (unwrapped instanceof COSArray array) {
            for (COSBase item : array) {
                COSBase itemValue = unwrapCosObject(item);
                if (itemValue instanceof COSString text) {
                    for (byte value : text.getBytes()) {
                        codes.add(value & 0xff);
                    }
                } else if (!(itemValue instanceof COSNumber)) {
                    return false;
                }
            }
            return true;
        }
        return false;
    }

    private static COSBase unwrapCosObject(COSBase base) {
        return base instanceof COSObject object ? object.getObject() : base;
    }

    /**
     * Removes only the invoice XML entries that Mustang will rebuild. Other
     * name trees, embedded files, and associated-file references remain in the
     * staging PDF so a metadata retry cannot discard unrelated document data.
     */
    private static void removeFacturxAttachmentReferences(PDDocument document) throws IOException {
        COSDictionary catalog = document.getDocumentCatalog().getCOSObject();
        COSArray associatedFiles = asArray(catalog.getDictionaryObject(AF));
        if (associatedFiles != null) {
            COSArray retained = new COSArray();
            boolean removed = false;
            for (COSBase item : associatedFiles) {
                if (isFacturxFileSpecification(item)) {
                    removed = true;
                } else {
                    retained.add(item);
                }
            }
            if (removed) {
                if (retained.size() == 0) {
                    catalog.removeItem(AF);
                } else {
                    catalog.setItem(AF, retained);
                }
            }
        }

        COSDictionary namesDictionary = asDictionary(catalog.getDictionaryObject(COSName.NAMES));
        if (namesDictionary == null) {
            return;
        }
        PDDocumentNameDictionary names = new PDDocumentNameDictionary(
            document.getDocumentCatalog(), namesDictionary);
        PDEmbeddedFilesNameTreeNode embeddedFiles = names.getEmbeddedFiles();
        if (embeddedFiles != null
            && !pruneFacturxNameTree(
                embeddedFiles,
                Collections.newSetFromMap(new IdentityHashMap<>()))) {
            namesDictionary.removeItem(COSName.EMBEDDED_FILES);
        }
    }

    private static boolean pruneFacturxNameTree(
        PDNameTreeNode<PDComplexFileSpecification> tree,
        Set<COSDictionary> visited) throws IOException {

        if (tree == null) {
            return false;
        }
        COSDictionary treeDictionary = tree.getCOSObject();
        if (!visited.add(treeDictionary)) {
            // A malformed cyclic name tree is retained for final validation;
            // do not recurse indefinitely or delete an unknown branch.
            return true;
        }

        Map<String, PDComplexFileSpecification> names = tree.getNames();
        if (names != null) {
            Map<String, PDComplexFileSpecification> retained = new LinkedHashMap<>();
            for (Map.Entry<String, PDComplexFileSpecification> entry : names.entrySet()) {
                PDComplexFileSpecification fileSpec = entry.getValue();
                if (fileSpec == null || !isFacturxFileSpecification(entry.getKey(), fileSpec)) {
                    retained.put(entry.getKey(), fileSpec);
                }
            }
            if (retained.size() != names.size()) {
                tree.setNames(retained.isEmpty() ? null : retained);
            }
        }

        List<PDNameTreeNode<PDComplexFileSpecification>> kids = tree.getKids();
        if (kids != null) {
            List<PDNameTreeNode<PDComplexFileSpecification>> retainedKids = new ArrayList<>();
            for (PDNameTreeNode<PDComplexFileSpecification> kid : kids) {
                if (pruneFacturxNameTree(kid, visited)) {
                    retainedKids.add(kid);
                }
            }
            if (retainedKids.size() != kids.size()) {
                if (tree.isRootNode() && tree.getNames() != null) {
                    // PDFBox's root-node setKids() clears /Names. Preserve a
                    // malformed-but-readable root carrying both branches.
                    COSArray retainedKidArray = new COSArray();
                    for (PDNameTreeNode<PDComplexFileSpecification> kid : retainedKids) {
                        retainedKidArray.add(kid);
                    }
                    treeDictionary.setItem(COSName.KIDS, retainedKidArray.size() == 0
                        ? null
                        : retainedKidArray);
                } else {
                    tree.setKids(retainedKids.isEmpty() ? null : retainedKids);
                }
            }
        }

        Map<String, PDComplexFileSpecification> remainingNames = tree.getNames();
        List<PDNameTreeNode<PDComplexFileSpecification>> remainingKids = tree.getKids();
        return (remainingNames != null && !remainingNames.isEmpty())
            || (remainingKids != null && !remainingKids.isEmpty());
    }

    private static void removeEmptyAcroForm(PDDocument document) {
        COSDictionary catalog = document.getDocumentCatalog().getCOSObject();
        COSDictionary acroForm = asDictionary(catalog.getDictionaryObject(COSName.ACRO_FORM));
        if (acroForm == null
            || hasDigitalSignature(document)
            || !isEmptyFields(acroForm)
            || hasWidgetAnnotations(document)) {
            return;
        }
        catalog.removeItem(COSName.ACRO_FORM);
    }

    private static boolean isEmptyFields(COSDictionary acroForm) {
        COSArray fields = asArray(acroForm.getDictionaryObject(COSName.FIELDS));
        return fields != null && fields.size() == 0;
    }

    private static boolean hasWidgetAnnotations(PDDocument document) {
        for (PDPage page : document.getPages()) {
            COSArray annotations = asArray(page.getCOSObject().getDictionaryObject(COSName.ANNOTS));
            if (annotations == null) {
                continue;
            }
            for (COSBase item : annotations) {
                COSDictionary annotation = asDictionary(item);
                if (annotation != null
                    && isName(annotation.getDictionaryObject(COSName.SUBTYPE), "Widget")) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void repairPdfResources(
        PDDocument document,
        PDResources resources,
        Map<COSDictionary, PDFont> replacements,
        Set<COSDictionary> visitedForms,
        Map<COSDictionary, Set<Integer>> usedFontCodes,
        boolean usageScanComplete) {

        if (resources == null) {
            return;
        }

        for (COSName fontName : resources.getFontNames()) {
            PDFont font;
            try {
                font = resources.getFont(fontName);
            } catch (Exception ignored) {
                // Leave malformed/unreadable resources for final validation.
                continue;
            }
            if (font == null) {
                continue;
            }

            COSDictionary originalDictionary = font.getCOSObject();
            PDFont replacement;
            if (replacements.containsKey(originalDictionary)) {
                replacement = replacements.get(originalDictionary);
            } else {
                replacement = embeddedStandard14Replacement(
                    document,
                    font,
                    usedFontCodes.get(originalDictionary),
                    usageScanComplete);
                // A null value is intentional: it records that this specific
                // original dictionary was inspected but could not be safely
                // mapped, avoiding repeated attempts in shared resources.
                replacements.put(originalDictionary, replacement);
            }
            if (replacement != null) {
                resources.put(fontName, replacement);
            }
        }

        for (COSName xObjectName : resources.getXObjectNames()) {
            try {
                PDXObject xObject = resources.getXObject(xObjectName);
                if (!(xObject instanceof PDFormXObject form)) {
                    continue;
                }
                COSDictionary formDictionary = form.getCOSObject();
                if (visitedForms.add(formDictionary)) {
                    repairPdfResources(
                        document,
                        form.getResources(),
                        replacements,
                        visitedForms,
                        usedFontCodes,
                        usageScanComplete);
                }
            } catch (Exception ignored) {
                // Leave an unreadable form resource for final validation.
            }
        }
    }

    private static PDFont embeddedStandard14Replacement(
        PDDocument document,
        PDFont font,
        Set<Integer> usedCodes,
        boolean usageScanComplete) {
        try {
            if (!(font instanceof PDSimpleFont simple)
                || isFontEmbedded(simple)
                || !usageScanComplete
                || usedCodes == null
                || usedCodes.isEmpty()
                || simple.isSymbolic()) {
                return null;
            }

            String standard14Name = standard14FamilyName(simple);
            if (standard14Name.isBlank()) {
                return null;
            }

            PDFontDescriptor descriptor = simple.getFontDescriptor();
            FontMapper mapper = FontMappers.instance();
            FontMapping<TrueTypeFont> mapping = mapper.getTrueTypeFont(standard14Name, descriptor);
            if (mapping == null || mapping.getFont() == null) {
                return null;
            }

            Encoding replacementEncoding = simple.getEncoding();
            if (!isPdfA3TrueTypeEncoding(replacementEncoding)) {
                if (!isWinAnsiEquivalent(simple, usedCodes)) {
                    return null;
                }
                replacementEncoding = WinAnsiEncoding.INSTANCE;
            }

            // Keep the source character codes stable. The original metric
            // arrays and any ToUnicode stream are copied below so PDF/A-3U
            // mappings survive the substitution when the source supplied
            // them. Non-PDF/A TrueType encodings are changed to WinAnsi only
            // after checking every code actually used by this font.
            PDTrueTypeFont replacement = PDTrueTypeFont.load(
                document, mapping.getFont(), replacementEncoding);
            preserveOriginalSimpleFontEntries(simple, replacement);
            return replacement;
        } catch (Exception ignored) {
            // Mapping, licensing, parsing, or embedding failures must not
            // turn a best-effort repair into a false-positive valid PDF.
            return null;
        }
    }

    private static boolean isPdfA3TrueTypeEncoding(Encoding encoding) {
        if (encoding == null) {
            return false;
        }
        String encodingName = encoding.getEncodingName();
        return "WinAnsiEncoding".equals(encodingName)
            || "MacRomanEncoding".equals(encodingName);
    }

    private static boolean isWinAnsiEquivalent(PDSimpleFont font, Set<Integer> usedCodes) {
        Encoding sourceEncoding = font.getEncoding();
        if (sourceEncoding == null) {
            return false;
        }
        for (int code : usedCodes) {
            String sourceName = sourceEncoding.getName(code);
            String winAnsiName = WinAnsiEncoding.INSTANCE.getName(code);
            if (sourceName == null || winAnsiName == null || !sourceName.equals(winAnsiName)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isFontEmbedded(PDSimpleFont font) {
        PDFontDescriptor descriptor = font.getFontDescriptor();
        return descriptor != null
            && (descriptor.getFontFile() != null
                || descriptor.getFontFile2() != null
                || descriptor.getFontFile3() != null);
    }

    private static String standard14FamilyName(PDSimpleFont font) {
        String baseName = normalizeFontName(font.getCOSObject().getNameAsString(COSName.BASE_FONT));
        if (isSupportedStandard14Family(baseName)) {
            return baseName;
        }

        PDFontDescriptor descriptor = font.getFontDescriptor();
        String descriptorName = descriptor == null ? "" : normalizeFontName(descriptor.getFontName());
        return isSupportedStandard14Family(descriptorName) ? descriptorName : "";
    }

    private static String normalizeFontName(String name) {
        if (name == null || name.isBlank()) {
            return "";
        }
        int subsetSeparator = name.indexOf('+');
        return subsetSeparator > 0 && subsetSeparator + 1 < name.length()
            ? name.substring(subsetSeparator + 1)
            : name;
    }

    private static boolean isSupportedStandard14Family(String name) {
        if (!Standard14Fonts.containsName(name)) {
            return false;
        }
        return switch (name) {
            case "Helvetica", "Helvetica-Bold", "Helvetica-Oblique", "Helvetica-BoldOblique",
                "Times-Roman", "Times-Bold", "Times-Italic", "Times-BoldItalic" -> true;
            default -> false;
        };
    }

    private static void preserveOriginalSimpleFontEntries(
        PDSimpleFont original,
        PDTrueTypeFont replacement) {

        COSDictionary originalDictionary = original.getCOSObject();
        COSDictionary replacementDictionary = replacement.getCOSObject();
        for (COSName key : List.of(
            COSName.FIRST_CHAR,
            COSName.LAST_CHAR,
            COSName.WIDTHS,
            COSName.TO_UNICODE)) {
            COSBase value = originalDictionary.getItem(key);
            if (value != null) {
                replacementDictionary.setItem(key, value);
            }
        }
    }


}
