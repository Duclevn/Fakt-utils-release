package com.facturxutils.desktop;

import com.facturxutils.cli.FacturxCli;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.nio.file.Files;

public final class FacturxDesktopLauncher {
    private static final String NATIVE_READY_PROPERTY = "peppolutils.native.ready";
    private static final String NATIVE_USAGE_PROPERTY = "peppolutils.native.usage";
    private static final String NATIVE_ROOT = "META-INF/peppol-utils-natives/";
    /** Packed beside the macOS libraries of the universal JAR, so it is extracted and verified with them. */
    private static final String DOCK_ICON = "peppol-utils-dock.png";
    private static final String APP_NAME = "Fakt-utils";
    /**
     * The window process stops at the C1 compiler: C2 compilation arenas cost
     * tens of megabytes of resident memory for no visible UI speed-up.
     * Workers keep the default tiered compiler for rule execution.
     */
    private static final List<String> DEFAULT_DESKTOP_JVM_OPTIONS = List.of(
            "-Xms32m",
            "-Xmx512m",
            "-XX:ReservedCodeCacheSize=64m",
            "-XX:MinHeapFreeRatio=10",
            "-XX:MaxHeapFreeRatio=20",
            "-XX:TieredStopAtLevel=1");

    private FacturxDesktopLauncher() {
    }

    public static void main(String[] args) throws Exception {
        if (isCommand(args)) {
            // In this JVM: a script reads the output and the exit code, and no window or JavaFX library is needed.
            FacturxCli.main(args);
            return;
        }
        if (!Boolean.getBoolean(NATIVE_READY_PROPERTY)) {
            Process relaunched = relaunchWithBundledNatives(args);
            if (relaunched != null) {
                System.out.println("PEPPOL_UTILS_CHILD_PID=" + relaunched.pid());
                return;
            }
        }
        retainNativeUsageLock();
        if (System.getProperty("os.name", "").startsWith("Mac")) {
            MacAppName.beforeStart(APP_NAME);
            FacturxDesktopApp.whenShown = () -> MacAppName.whenShown(APP_NAME);
        }
        FacturxDesktopApp.main(args);
    }

    /**
     * Whether the command line is one for {@link FacturxCli} rather than an invoice to open in the window. A mistyped
     * command counts as well: a script must get an error and an exit code, not a window. The native Windows
     * executable has no console and does not come here.
     */
    static boolean isCommand(String[] args) {
        if (args.length == 0 || args[0].isBlank()) {
            return false;
        }
        String first = args[0].strip();
        String lower = first.toLowerCase(Locale.ROOT);
        // Finder once passed -psn_<number> to every application it started.
        return !lower.endsWith(".pdf") && !lower.endsWith(".xml") && !lower.startsWith("-psn_");
    }

    static List<String> restartCommand(Path invoice) throws URISyntaxException {
        String executable = ProcessHandle.current().info().command().orElseThrow();
        Path application = "runtime".equals(System.getProperty("org.graalvm.nativeimage.imagecode")) ? null
            : Path.of(FacturxDesktopLauncher.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        return restartCommand(executable, application, invoice, application == null ? List.of()
            : ManagementFactory.getRuntimeMXBean().getInputArguments());
    }

    /** Only reopen the invoice. Worker arguments and native library locks belong to the old process. */
    static List<String> restartCommand(String executable, Path application, Path invoice) {
        return restartCommand(executable, application, invoice, List.of());
    }

    static List<String> restartCommand(String executable, Path application, Path invoice, List<String> options) {
        List<String> command = new ArrayList<>();
        command.add(executable);
        if (application != null) {
            command.addAll(userOptions(options));
            if (Files.isDirectory(application)) {
                command.add("--enable-native-access=ALL-UNNAMED");
                command.add("-Djavafx.enablePreview=true");
                command.add("-cp");
                command.add(System.getProperty("java.class.path"));
                command.add(FacturxDesktopLauncher.class.getName());
            } else {
                command.add("-jar");
                command.add(application.toString());
            }
        }
        if (invoice != null) {
            command.add(invoice.toAbsolutePath().toString());
        }
        return List.copyOf(command);
    }

    private static List<String> userOptions(List<String> options) {
        return options.stream().filter(option -> option.startsWith("-Xms") || option.startsWith("-Xmx")
            || option.startsWith("-XX:ReservedCodeCacheSize=") || option.startsWith("-XX:TieredStopAtLevel=")
            || option.startsWith("-D") && !option.startsWith("-D" + Messages.PROPERTY + "=")
                && !option.startsWith("-D" + NATIVE_READY_PROPERTY + "=")
                && !option.startsWith("-D" + NATIVE_USAGE_PROPERTY + "=")
                && !option.startsWith("-Djava.library.path=") && !option.startsWith("-Djavafx.enablePreview="))
            .toList();
    }

    private static void retainNativeUsageLock() {
        String configuredDirectory = System.getProperty(NATIVE_USAGE_PROPERTY, "").trim();
        if (configuredDirectory.isEmpty()) {
            return;
        }
        try {
            NativeLibraryCache.retainUsageLock(Path.of(configuredDirectory));
        } catch (RuntimeException ignored) {
            // Cache retention is best effort; desktop startup must continue.
        }
    }

    private static Process relaunchWithBundledNatives(String[] args)
            throws IOException, URISyntaxException {
        Path applicationJar = Path.of(FacturxDesktopLauncher.class
                .getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toURI());
        if (!Files.isRegularFile(applicationJar)) {
            return null;
        }

        String platform = currentPlatform();
        String resourcePrefix = NATIVE_ROOT + platform + "/";
        Path nativeDirectory = extractNatives(applicationJar, platform, resourcePrefix);
        if (nativeDirectory == null) {
            return null;
        }

        Path javaRuntime = javaExecutable();
        if (!Files.isRegularFile(javaRuntime)) {
            throw new IOException("The Java runtime that started Fakt-utils is missing: " + javaRuntime);
        }
        List<String> command = new ArrayList<>();
        command.add(javaRuntime.toString());
        command.addAll(desktopJvmOptions(ManagementFactory.getRuntimeMXBean().getInputArguments()));
        userOptions(ManagementFactory.getRuntimeMXBean().getInputArguments()).stream()
            .filter(option -> option.startsWith("-D")).forEach(command::add);
        command.addAll(dockOptions(platform, nativeDirectory));
        command.add("--enable-native-access=ALL-UNNAMED");
        command.add("-Djavafx.enablePreview=true");
        command.add("-Djava.library.path=" + nativeDirectory);
        command.add("-D" + NATIVE_READY_PROPERTY + "=true");
        command.add("-D" + NATIVE_USAGE_PROPERTY + "=" + nativeDirectory);
        String language = System.getProperty(Messages.PROPERTY);
        if (language != null) {
            command.add("-D" + Messages.PROPERTY + "=" + language);
        }
        command.add("-jar");
        command.add(applicationJar.toString());
        command.addAll(List.of(args));
        return new ProcessBuilder(command).inheritIO().start();
    }

    static List<String> desktopJvmOptions(List<String> currentArguments) {
        List<String> effective = new ArrayList<>();
        for (String fallback : DEFAULT_DESKTOP_JVM_OPTIONS) {
            String optionName = fallback.substring(0, fallback.indexOf('=') + 1);
            if (optionName.isEmpty()) {
                optionName = fallback.startsWith("-Xms") ? "-Xms" : "-Xmx";
            }
            String prefix = optionName;
            // The JVM honours the last occurrence of a repeated option.
            effective.add(currentArguments.stream()
                .filter(argument -> argument.startsWith(prefix))
                .reduce((first, second) -> second)
                .orElse(fallback));
        }
        return List.copyOf(effective);
    }

    /** JavaFX shows this picture in the macOS Dock; without it the Dock has the icon of a command-line program. */
    static List<String> dockOptions(String platform, Path nativeDirectory) {
        Path icon = nativeDirectory.resolve(DOCK_ICON);
        return platform.startsWith("macos-") && Files.isRegularFile(icon) ? List.of("-Xdock:icon=" + icon) : List.of();
    }

    static Path extractNatives(Path applicationJar, String platform, String resourcePrefix)
            throws IOException {
        return NativeLibraryCache.extract(applicationJar, platform, resourcePrefix);
    }

    static String currentPlatform() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String architecture = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        boolean arm64 = architecture.equals("aarch64") || architecture.equals("arm64");
        boolean x64 = architecture.equals("amd64") || architecture.equals("x86_64") || architecture.equals("x64");

        if (os.contains("win") && x64) {
            return "windows-x64";
        }
        if (os.contains("linux") && x64) {
            return "linux-x64";
        }
        if (os.contains("linux") && arm64) {
            return "linux-arm64";
        }
        if (os.contains("mac") || os.contains("darwin")) {
            if (arm64) {
                return "macos-arm64";
            }
            // An Intel build of Java also reports x86_64 on an Apple Silicon Mac, where Rosetta runs it.
            throw new IllegalStateException(
                "On macOS, Fakt-utils needs a Mac with Apple Silicon and the ARM64 (aarch64) build of Java.");
        }
        throw new IllegalStateException("Unsupported operating system or CPU architecture: "
                + System.getProperty("os.name") + " / " + System.getProperty("os.arch"));
    }

    private static Path javaExecutable() {
        String executable = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")
                ? "java.exe"
                : "java";
        return Path.of(System.getProperty("java.home"), "bin", executable);
    }
}
