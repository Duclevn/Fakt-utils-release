import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Helpers for the native worker's reachability metadata. Run with the JDK source launcher and the
 * shaded desktop JAR on the class path (it supplies Jackson):
 *
 * <pre>
 * java -cp fakt-utils.jar tools/NativeMetadataTool.java interpreter-jar &lt;in.jar&gt; &lt;out.jar&gt;
 * java -cp fakt-utils.jar tools/NativeMetadataTool.java filter &lt;agent-dir&gt; &lt;out-dir&gt;
 * </pre>
 *
 * <p>{@code interpreter-jar} copies a JAR without Rhino's bytecode compiler. A native image cannot
 * define classes at run time, so veraPDF's Rhino must use its interpreter; tracing a JAR that lacks
 * the compiler makes the tracing agent record only the interpreter's code paths.
 *
 * <p>{@code filter} turns the tracing agent's output into the committed metadata: it drops entries
 * that exist only because a JVM generated classes at run time, drops native-library (*.dll)
 * resources, sorts everything so regeneration
 * produces small diffs, and refuses output that mentions a local path or user name. It also widens
 * every traced JAXB model class (a class whose package has an {@code ObjectFactory}) to all of its
 * declared fields and constructors: JAXB reads, writes and creates exactly the elements present in
 * a document, so a trace records only the elements of the sample invoices, and an invoice with any
 * other element would otherwise fail in the native worker. For the same reason it registers the
 * public methods and fields of every class in veraPDF's validation model, traced or not: veraPDF's
 * Rhino rule scripts call the model's getters by reflection, and which model classes a validation
 * reaches depends on the objects in the PDF. The input may be the committed
 * {@code generated} directory itself, so the filter can be rerun without a new trace.
 */
public final class NativeMetadataTool {
    private static final String RHINO_COMPILER_PREFIX = "org/mozilla/javascript/optimizer/Codegen";
    private static final List<String> DROPPED_TYPE_PREFIXES = List.of(
        "org.mozilla.javascript.optimizer.", "org.mozilla.javascript.gen.");
    private static final Pattern LOCAL_DATA = Pattern.compile(
        "(?i)(?:^|[\\s\\\\/\"'=])[a-z]:[\\\\/]|\\\\\\\\|/(users|home|tmp|var)/|\\bappdata\\b|\\bworker-jobs?\\b|peppol-utils-worker-job");
    private static final List<String> SECTIONS = List.of("reflection", "resources", "serialization", "jni", "foreign");
    private static final String FILE_NAME = "reachability-metadata.json";
    private static final List<String> VERAPDF_MODEL_PREFIXES = List.of("org/verapdf/model/", "org/verapdf/gf/model/");

    private NativeMetadataTool() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length == 3 && args[0].equals("interpreter-jar")) {
            interpreterJar(Path.of(args[1]), Path.of(args[2]));
        } else if (args.length == 3 && args[0].equals("filter")) {
            filter(Path.of(args[1]), Path.of(args[2]));
        } else {
            System.err.println("usage: NativeMetadataTool interpreter-jar <in.jar> <out.jar>");
            System.err.println("       NativeMetadataTool filter <agent-dir> <out-dir>");
            System.exit(2);
        }
    }

    private static void interpreterJar(Path source, Path target) throws IOException {
        int removed = 0;
        try (ZipFile zip = new ZipFile(source.toFile());
             OutputStream file = Files.newOutputStream(target);
             ZipOutputStream out = new ZipOutputStream(file)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.getName().startsWith(RHINO_COMPILER_PREFIX)) {
                    removed++;
                    continue;
                }
                ZipEntry copy = new ZipEntry(entry.getName());
                copy.setTime(entry.getTime());
                out.putNextEntry(copy);
                if (!entry.isDirectory()) {
                    try (InputStream in = zip.getInputStream(entry)) {
                        in.transferTo(out);
                    }
                }
                out.closeEntry();
            }
        }
        if (removed == 0) {
            throw new IOException("No Rhino bytecode compiler entries found in " + source);
        }
        System.out.println("Wrote " + target + " without " + removed + " Rhino compiler entries.");
    }

    private static void filter(Path agentDirectory, Path outputDirectory) throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        JsonNode root = mapper.readTree(Files.readAllBytes(agentDirectory.resolve(FILE_NAME)));
        ObjectNode result = mapper.createObjectNode();
        int dropped = 0;
        int droppedLibraries = 0;
        int widened = 0;
        int modelEntries = 0;
        for (var field = root.fields(); field.hasNext(); ) {
            String key = field.next().getKey();
            if (!SECTIONS.contains(key)) {
                throw new IOException("Unexpected metadata section '" + key
                    + "'; extend NativeMetadataTool before committing it.");
            }
        }
        for (String section : SECTIONS) {
            JsonNode node = root.get(section);
            if (node == null || !node.isArray()) {
                continue;
            }
            List<JsonNode> kept = new ArrayList<>();
            for (JsonNode entry : node) {
                String type = entry.path("type").asText("");
                if (section.equals("resources") && isNativeLibrary(entry)) {
                    droppedLibraries++;
                } else if (DROPPED_TYPE_PREFIXES.stream().anyMatch(type::startsWith)) {
                    dropped++;
                } else if (section.equals("reflection") && isJaxbModel(type)) {
                    kept.add(widenJaxbModel((ObjectNode) entry));
                    widened++;
                } else {
                    kept.add(entry);
                }
            }
            if (section.equals("reflection")) {
                modelEntries += addVeraPdfModel(mapper, kept);
            }
            // Traces merged from several runs repeat entries; each is registered once.
            List<JsonNode> unique = new ArrayList<>(new LinkedHashSet<>(kept));
            unique.sort(Comparator.comparing(NativeMetadataTool::sortKey));
            ArrayNode array = mapper.createArrayNode();
            unique.forEach(array::add);
            result.set(section, array);
        }
        DefaultPrettyPrinter printer = new DefaultPrettyPrinter();
        printer.indentArraysWith(DefaultIndenter.SYSTEM_LINEFEED_INSTANCE);
        String text = mapper.writer(printer).writeValueAsString(result).replace("\r\n", "\n") + "\n";
        var matcher = LOCAL_DATA.matcher(text);
        if (matcher.find()) {
            int from = Math.max(0, matcher.start() - 60);
            throw new IOException("Metadata mentions local data near: "
                + text.substring(from, Math.min(text.length(), matcher.end() + 60)).replace('\n', ' '));
        }
        Files.createDirectories(outputDirectory);
        Files.writeString(outputDirectory.resolve(FILE_NAME), text, StandardCharsets.UTF_8);
        System.out.println("Wrote " + outputDirectory.resolve(FILE_NAME) + " (" + result.size()
            + " sections, dropped " + dropped + " interpreter-incompatible entries and "
            + droppedLibraries + " native library resources, widened "
            + widened + " JAXB model classes, registered " + modelEntries + " veraPDF model classes).");
    }

    /**
     * True for a resource entry that names a native library. JavaFX extracts its DLLs from the class
     * path on a JVM; the native desktop loads them from the javafx folder beside the executable, so
     * embedding them in the image would only add their size.
     */
    private static boolean isNativeLibrary(JsonNode entry) {
        String name = entry.path("glob").asText(entry.path("pattern").asText(""));
        return name.toLowerCase(java.util.Locale.ROOT).endsWith(".dll");
    }

    /** True for a class in a JAXB-generated package of the class path (the shaded desktop JAR). */
    private static boolean isJaxbModel(String type) {
        int dot = type.lastIndexOf('.');
        if (dot <= 0 || type.endsWith("[]")) {
            return false;
        }
        String directory = type.substring(0, dot).replace('.', '/');
        ClassLoader loader = ClassLoader.getSystemClassLoader();
        return loader.getResource(directory + "/ObjectFactory.class") != null
            && loader.getResource(type.replace('.', '/') + ".class") != null;
    }

    /** Registers every class of veraPDF's validation model on the class path for public reflection. */
    private static int addVeraPdfModel(ObjectMapper mapper, List<JsonNode> entries) throws IOException {
        Map<String, ObjectNode> byType = new HashMap<>();
        for (JsonNode entry : entries) {
            if (entry.path("type").isTextual()) {
                byType.put(entry.path("type").asText(), (ObjectNode) entry);
            }
        }
        Set<String> classes = new TreeSet<>();
        for (String element : System.getProperty("java.class.path").split(File.pathSeparator)) {
            if (!element.endsWith(".jar")) {
                continue;
            }
            try (ZipFile zip = new ZipFile(element)) {
                Enumeration<? extends ZipEntry> zipEntries = zip.entries();
                while (zipEntries.hasMoreElements()) {
                    String name = zipEntries.nextElement().getName();
                    if (name.endsWith(".class") && !name.endsWith("package-info.class")
                        && VERAPDF_MODEL_PREFIXES.stream().anyMatch(name::startsWith)) {
                        classes.add(name.substring(0, name.length() - ".class".length()).replace('/', '.'));
                    }
                }
            }
        }
        if (classes.isEmpty()) {
            throw new IOException("No veraPDF model classes found on the class path; run with the shaded JAR.");
        }
        for (String type : classes) {
            ObjectNode entry = byType.get(type);
            if (entry == null) {
                entry = mapper.createObjectNode().put("type", type);
                entries.add(entry);
            }
            entry.put("allPublicMethods", true);
            entry.put("allPublicFields", true);
        }
        return classes.size();
    }

    private static JsonNode widenJaxbModel(ObjectNode entry) {
        entry.remove("fields");
        entry.put("allDeclaredFields", true);
        entry.put("allDeclaredConstructors", true);
        if (entry.path("type").asText("").endsWith(".ObjectFactory")) {
            entry.remove("methods");
            entry.put("allDeclaredMethods", true);
        }
        return entry;
    }

    private static String sortKey(JsonNode entry) {
        return entry.path("module").asText("") + "|" + entry.path("type").asText("")
            + "|" + entry.path("glob").asText("") + "|" + entry.path("bundle").asText("")
            + "|" + entry.toString();
    }
}
