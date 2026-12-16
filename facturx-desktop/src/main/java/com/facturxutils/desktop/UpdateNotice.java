package com.facturxutils.desktop;

import com.facturxutils.desktop.worker.UpdateCheck;

/** What Check for updates says; {@code page} is the page its button opens, or null when there is none to offer. */
record UpdateNotice(String header, String text, String button, String page) {

    static UpdateNotice of(String released, String installed, boolean store) {
        if (!UpdateCheck.isVersion(released)) {
            throw new IllegalArgumentException("Not a version");
        }
        boolean known = UpdateCheck.isVersion(installed);
        if (known && !UpdateCheck.isNewer(released, installed)) {
            return new UpdateNotice("Fakt-utils is up to date",
                "You have " + installed + ". The newest release is " + released + ".", "", null);
        }
        String have = known ? "You have " + installed + "." : "This is a development build.";
        return store
            ? new UpdateNotice("Fakt-utils " + released + " is available", have
                + " Your copy comes from the Microsoft Store, which can offer a new version some days later.",
                "Open the Store page", UpdateCheck.STORE_PAGE)
            : new UpdateNotice("Fakt-utils " + released + " is available", have
                + " Nothing is downloaded until you choose a file on the download page.",
                "Open the download page", UpdateCheck.RELEASE_PAGE);
    }
}
