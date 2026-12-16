package com.facturxutils.core;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.WritableByteChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Shared staging and replacement boundary for strict save operations. */
final class AtomicFileSupport {
    private AtomicFileSupport() {
    }

    static void writeFully(WritableByteChannel channel, ByteBuffer buffer) throws IOException {
        while (buffer.hasRemaining()) {
            if (channel.write(buffer) <= 0) {
                throw new IOException("Could not write all XML bytes to the staged file.");
            }
        }
    }

    @FunctionalInterface
    interface FileCopier {
        void copy(Path source, Path destination) throws IOException;
    }

    static void replace(Path temp, Path target) throws Exception {
        replace(temp, target, (source, destination) ->
            Files.copy(source, destination, StandardCopyOption.REPLACE_EXISTING));
    }

    static void replace(Path temp, Path target, FileCopier backupCopier) throws Exception {
        Path absoluteTarget = target.toAbsolutePath();
        Path backup = null;
        // Set only once the whole original is in the backup: a backup that failed
        // mid-copy is incomplete and must never be written over the original.
        boolean backupComplete = false;
        boolean replacementSucceeded = false;
        boolean restoreSucceeded = false;
        try {
            if (Files.exists(absoluteTarget)) {
                backup = temporarySibling(absoluteTarget.getParent(), ".facturx-replace-backup-", ".bak");
                backupCopier.copy(absoluteTarget, backup);
                backupComplete = true;
            }
            moveReplacing(temp, absoluteTarget);
            replacementSucceeded = true;
        } catch (Exception replacementFailure) {
            if (backupComplete) {
                try {
                    Files.copy(backup, absoluteTarget, StandardCopyOption.REPLACE_EXISTING);
                    restoreSucceeded = true;
                } catch (Exception restoreFailure) {
                    replacementFailure.addSuppressed(restoreFailure);
                    throw new IOException(
                        "Could not replace " + absoluteTarget
                            + ". The original invoice is still available at " + backup.toAbsolutePath(),
                        replacementFailure);
                }
            }
            throw replacementFailure;
        } finally {
            // The original was never touched when the backup is incomplete, so the
            // partial copy is only clutter. A complete backup that could not be
            // restored is kept: the thrown message points the user at it.
            if (backup != null && (replacementSucceeded || restoreSucceeded || !backupComplete)) {
                deleteQuietly(backup);
            }
        }
    }

    static Path temporarySibling(Path parent, String prefix, String suffix) throws IOException {
        return Files.createTempFile(parent, prefix, suffix);
    }

    @FunctionalInterface
    interface StagedFileWriter {
        void write(Path staged) throws IOException;
    }

    /** Publish a complete new output without replacing an existing destination. */
    static void writeNew(Path target, StagedFileWriter writer) throws IOException {
        Path absoluteTarget = target.toAbsolutePath();
        Path staged = temporarySibling(absoluteTarget.getParent(), ".facturx-conversion-", ".tmp");
        try {
            writer.write(staged);
            // ATOMIC_MOVE may replace an existing target even without REPLACE_EXISTING.
            // Use the no-replacement move contract, with staging on the same filesystem.
            Files.move(staged, absoluteTarget);
        } finally {
            deleteQuietly(staged);
        }
    }

    private static void moveReplacing(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static void deleteQuietly(Path path) {
        if (path != null) {
            try {
                Files.deleteIfExists(path);
            } catch (Exception ignored) {
                // Best effort cleanup for temporary save output.
            }
        }
    }
}
