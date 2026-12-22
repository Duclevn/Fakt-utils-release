package com.facturxutils.desktop;

import com.facturxutils.desktop.worker.UpdateCheck;

/** What Check for updates says; {@code page} is the page its button opens, or null when there is none to offer. */
record UpdateNotice(String header, String text, String button, String page) {

    static UpdateNotice of(String released, String installed, boolean store) {
        if (!UpdateCheck.isVersion(released)) {
            throw new IllegalArgumentException(Messages.text("invalid.version"));
        }
        boolean known = UpdateCheck.isVersion(installed);
        if (known && !UpdateCheck.isNewer(released, installed)) {
            return new UpdateNotice(Messages.text("fakt.utils.is.up.to.date"),
                Messages.text("you.have.format", installed, released), "", null);
        }
        String have = known ? Messages.text("updates.installed", installed) : Messages.text("this.is.a.development.build");
        return store
            ? new UpdateNotice(Messages.text("is.available.format", released), Messages.text("your.copy.comes.from.the.microsoft.store.format", have),
                Messages.text("open.the.store.page"), UpdateCheck.STORE_PAGE)
            : new UpdateNotice(Messages.text("is.available.format", released), Messages.text("nothing.is.downloaded.until.you.choose.a.format", have),
                Messages.text("open.the.download.page"), UpdateCheck.RELEASE_PAGE);
    }
}
