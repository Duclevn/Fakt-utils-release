package com.facturxutils.desktop;

/**
 * Why the workbench is loading a document, which decides what happens to the generated and
 * converted XML tabs it has open.
 */
enum DocumentReload {
    /** The user opened another invoice; the unsaved-changes guard has already run. */
    OPEN(false),
    /** The invoice that was just saved is loaded again; saving it is not consent to discard other work. */
    AFTER_SAVE(true);

    private final boolean keepsGeneratedTabs;

    DocumentReload(boolean keepsGeneratedTabs) {
        this.keepsGeneratedTabs = keepsGeneratedTabs;
    }

    boolean keepsGeneratedTabs() {
        return keepsGeneratedTabs;
    }
}
