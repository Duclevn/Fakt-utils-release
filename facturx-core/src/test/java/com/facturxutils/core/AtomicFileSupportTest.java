package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AtomicFileSupportTest {
    @TempDir Path directory;

    @Test
    void failedStagingLeavesNoOutputOrTemporaryFile() throws Exception {
        Path target = directory.resolve("invoice.xml");
        assertThrows(IOException.class, () -> AtomicFileSupport.writeNew(target, staged -> {
            Files.writeString(staged, "partial");
            throw new IOException("Simulated write failure");
        }));
        assertFalse(Files.exists(target));
        try (var files = Files.list(directory)) {
            assertEquals(0, files.count());
        }
    }

    @Test
    void doesNotReplaceDestinationCreatedDuringStaging() throws Exception {
        Path target = directory.resolve("invoice.xml");
        assertThrows(FileAlreadyExistsException.class, () -> AtomicFileSupport.writeNew(target, staged -> {
            Files.writeString(staged, "converted");
            Files.writeString(target, "another writer");
        }));
        assertEquals("another writer", Files.readString(target));
        try (var files = Files.list(directory)) {
            assertEquals(1, files.count());
        }
    }

    @Test
    void failedBackupCopyNeverOverwritesTheOriginalWithTheIncompleteBackup() throws Exception {
        Path target = directory.resolve("invoice.xml");
        Path staged = directory.resolve("staged.xml");
        Files.writeString(target, "original");
        Files.writeString(staged, "updated");

        assertThrows(IOException.class, () -> AtomicFileSupport.replace(staged, target, (source, backup) -> {
            Files.writeString(backup, "orig");
            throw new IOException("Simulated backup failure");
        }));

        assertEquals("original", Files.readString(target));
        assertEquals("updated", Files.readString(staged));
        try (var files = Files.list(directory)) {
            assertEquals(2, files.count());
        }
    }

    @Test
    void failedReplacementRestoresTheCompleteBackup() throws Exception {
        Path target = directory.resolve("invoice.xml");
        Files.writeString(target, "original");

        assertThrows(IOException.class, () -> AtomicFileSupport.replace(directory.resolve("missing.xml"), target));

        assertEquals("original", Files.readString(target));
        try (var files = Files.list(directory)) {
            assertEquals(1, files.count());
        }
    }

    @Test
    void publishesExactBytes() throws Exception {
        byte[] expected = {0, 1, 2, (byte) 255};
        Path target = directory.resolve("invoice.xml");
        AtomicFileSupport.writeNew(target, staged -> Files.write(staged, expected));
        assertArrayEquals(expected, Files.readAllBytes(target));
    }
}
