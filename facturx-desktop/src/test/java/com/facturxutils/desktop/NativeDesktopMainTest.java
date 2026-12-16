package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NativeDesktopMainTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void onlyAJobCommandLineSelectsTheWorkerRole() {
        assertTrue(NativeDesktopMain.isWorkerCommand(new String[] {"--job", "."}));
        assertFalse(NativeDesktopMain.isWorkerCommand(new String[] {}));
        assertFalse(NativeDesktopMain.isWorkerCommand(null));
        assertFalse(NativeDesktopMain.isWorkerCommand(new String[] {"invoice.xml"}));
        assertFalse(NativeDesktopMain.isWorkerCommand(new String[] {"invoice.xml", "--job"}));
    }

    @Test
    void theWindowHeapLimitIsANoOpOnAJvm() {
        org.junit.jupiter.api.Assertions.assertDoesNotThrow(NativeDesktopMain::limitWindowFreeHeap);
    }

    @Test
    void pointsJavaFxAndTlsAtTheFoldersBesideTheExecutable() throws Exception {
        Path executable = temporaryDirectory.resolve("Fakt-utils.exe");
        Path javafx = Files.createDirectory(temporaryDirectory.resolve("javafx"));
        Path store = Files.write(temporaryDirectory.resolve("cacerts"), new byte[] {1});

        Properties properties = new Properties();
        NativeDesktopMain.configureUiRuntime(properties, executable);

        assertEquals(javafx.toAbsolutePath().normalize().toString(),
            properties.getProperty("java.library.path"));
        assertEquals(store.toAbsolutePath().normalize().toString(),
            properties.getProperty("javax.net.ssl.trustStore"));
    }

    @Test
    void leavesMissingFoldersAndAnExplicitTrustStoreAlone() throws Exception {
        Path executable = temporaryDirectory.resolve("Fakt-utils.exe");

        Properties bare = new Properties();
        NativeDesktopMain.configureUiRuntime(bare, executable);
        assertNull(bare.getProperty("java.library.path"));
        assertNull(bare.getProperty("javax.net.ssl.trustStore"));

        Files.write(temporaryDirectory.resolve("cacerts"), new byte[] {1});
        Properties explicit = new Properties();
        explicit.setProperty("javax.net.ssl.trustStore", "custom-store");
        NativeDesktopMain.configureUiRuntime(explicit, executable);
        assertEquals("custom-store", explicit.getProperty("javax.net.ssl.trustStore"));

        Properties none = new Properties();
        NativeDesktopMain.configureUiRuntime(none, null);
        assertTrue(none.isEmpty());
    }

    @Test
    void aDirectoryNamedCacertsIsNotATrustStore() throws Exception {
        Path executable = temporaryDirectory.resolve("Fakt-utils.exe");
        Files.createDirectory(temporaryDirectory.resolve("cacerts"));

        Properties properties = new Properties();
        NativeDesktopMain.configureUiRuntime(properties, executable);

        assertNull(properties.getProperty("javax.net.ssl.trustStore"));
    }
}
