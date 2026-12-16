package com.facturxutils.desktop.worker;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Static checks of the native worker's reachability metadata for classes the
 * tracing agent records only when a traced document happens to need them.
 */
class NativeWorkerMetadataTest {
    private static final String ADAPTER_PACKAGE = "com/helger/jaxb/adapter/";
    private static final Path METADATA = Path.of("native-worker", "metadata");

    @Test
    void everyJaxbDateTimeAdapterCanBeCreatedByReflection() throws Exception {
        String metadata = Files.readString(METADATA.resolve("manual/reachability-metadata.json"),
                StandardCharsets.UTF_8)
            + Files.readString(METADATA.resolve("generated/reachability-metadata.json"), StandardCharsets.UTF_8);
        List<String> adapters = adapterClasses();
        assertFalse(adapters.isEmpty(), "no class found in " + ADAPTER_PACKAGE);
        List<String> missing = new ArrayList<>();
        for (String adapter : adapters) {
            Pattern registered = Pattern.compile("\"type\"\\s*:\\s*\"" + Pattern.quote(adapter)
                + "\"\\s*,\\s*\"methods\"\\s*:\\s*\\[[^\\]]*\"<init>\"");
            if (!registered.matcher(metadata).find()) {
                missing.add(adapter);
            }
        }
        assertTrue(missing.isEmpty(), "JAXB adapters without a reflective constructor: " + missing);
    }

    /** Every XmlAdapter in the package, read from the jar or directory that holds it. */
    private static List<String> adapterClasses() throws IOException, URISyntaxException, ClassNotFoundException {
        Class<?> anchor = Class.forName("com.helger.jaxb.adapter.AdapterXMLOffsetDateTime");
        Path source = Path.of(anchor.getProtectionDomain().getCodeSource().getLocation().toURI());
        List<String> names = new ArrayList<>();
        if (Files.isDirectory(source)) {
            try (Stream<Path> files = Files.list(source.resolve(ADAPTER_PACKAGE))) {
                files.map(file -> ADAPTER_PACKAGE + file.getFileName()).forEach(names::add);
            }
        } else {
            try (JarFile jar = new JarFile(source.toFile())) {
                Enumeration<JarEntry> entries = jar.entries();
                while (entries.hasMoreElements()) {
                    String name = entries.nextElement().getName();
                    if (name.startsWith(ADAPTER_PACKAGE) && name.indexOf('/', ADAPTER_PACKAGE.length()) < 0) {
                        names.add(name);
                    }
                }
            }
        }
        List<String> adapters = new ArrayList<>();
        for (String name : names) {
            if (!name.endsWith(".class") || name.contains("$")) {
                continue;
            }
            String className = name.substring(0, name.length() - ".class".length()).replace('/', '.');
            Class<?> type = Class.forName(className, false, anchor.getClassLoader());
            if (jakarta.xml.bind.annotation.adapters.XmlAdapter.class.isAssignableFrom(type)) {
                adapters.add(className);
            }
        }
        return adapters;
    }
}
