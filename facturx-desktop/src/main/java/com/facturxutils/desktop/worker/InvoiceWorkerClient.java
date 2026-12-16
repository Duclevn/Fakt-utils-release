package com.facturxutils.desktop.worker;

import com.facturxutils.core.ValidationReport;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Parent-side lifecycle boundary for one isolated worker process. A client has
 * one active invocation; callers that need parallel jobs use separate clients.
 */
public final class InvoiceWorkerClient implements AutoCloseable {
    public static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(2);
    static final String SUPPLEMENTAL_PDF_FILE = "source.pdf";
    /** After this many stderr bytes the rest is only drained, never inspected. */
    private static final long STDERR_RETAINED_CHARS = 64L * 1024L;
    private static final int STDERR_KEEP_LIMIT = 16 * 1024;
    private static final Duration STDERR_WAIT = Duration.ofSeconds(2);
    /** A qualified Java throwable class name, as the JVM prints it for an uncaught one. */
    private static final Pattern THROWABLE_NAME = Pattern.compile(
        "(?<![\\w$.])((?:[A-Za-z_$][\\w$]*\\.)+[A-Za-z_$][\\w$]*(?:Error|Exception))(?![\\w$])");
    private static final Duration PROCESS_KILL_GRACE = Duration.ofMillis(750);
    /**
     * How long {@link #close()} waits for an active call to end and delete its job directory:
     * the kill grace twice and the standard-error wait, with a margin.
     */
    private static final Duration CLOSE_CLEANUP_WAIT = Duration.ofSeconds(5);
    /** Leeway between the clock read before a launch and the start time Windows records. */
    private static final Duration START_TIME_TOLERANCE = Duration.ofSeconds(1);
    /** System property naming a native worker executable to use instead of any packaged worker. */
    static final String NATIVE_EXECUTABLE_PROPERTY = "peppolutils.worker.nativeExecutable";
    /**
     * What the user is told when the native desktop's own executable cannot act as the worker.
     * The native build has no JVM to fall back on, and a native result is never retried on one.
     */
    static final String NATIVE_COMPONENT_HINT =
        "Reinstall Fakt-utils, or use the universal JAR instead (it needs Java 25).";
    /**
     * The worker only needs runtime plumbing.  In particular, forwarding the
     * complete desktop environment would leak CI tokens and provider secrets
     * whose names do not follow a single naming convention.
     */
    private static final Set<String> WORKER_ENVIRONMENT_ALLOWLIST = Set.of(
        "PATH", "SYSTEMROOT", "WINDIR", "COMSPEC", "TEMP", "TMP", "TMPDIR",
        "HOME", "USERPROFILE", "JAVA_HOME", "LANG", "LC_ALL", "LANGUAGE");

    private final Duration timeout;
    private final WorkerCommandStrategy commandStrategy;
    private final Supplier<NativeWorker> workerSelection;
    private final ExecutorService executor;
    private final AtomicReference<LaunchedWorker> activeProcess = new AtomicReference<>();
    private final AtomicBoolean active = new AtomicBoolean();
    private final AtomicBoolean cancellationRequested = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();
    /** Whether the last job was started on the native desktop's own executable. */
    private final AtomicBoolean desktopSelfWorker = new AtomicBoolean();

    public InvoiceWorkerClient() {
        this(DEFAULT_TIMEOUT);
    }

    public InvoiceWorkerClient(Duration timeout) {
        this(timeout, null);
    }

    /** Use an explicit executable/argument prefix for a packaged launcher. */
    public InvoiceWorkerClient(Duration timeout, WorkerCommandStrategy commandStrategy) {
        this(timeout, commandStrategy, InvoiceWorkerClient::currentNativeWorker);
    }

    /** The public constructor with a replaceable worker selection, for tests. */
    InvoiceWorkerClient(
        Duration timeout,
        WorkerCommandStrategy commandStrategy,
        Supplier<NativeWorker> workerSelection
    ) {
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("Worker timeout must be positive.");
        }
        this.timeout = timeout;
        this.commandStrategy = commandStrategy;
        this.workerSelection = workerSelection;
        this.executor = Executors.newVirtualThreadPerTaskExecutor();
    }

    public CompletableFuture<WorkerResult> executeAsync(WorkerRequest request) {
        return executeAsync(request, null, null);
    }

    /**
     * Execute using a path-backed primary payload.  The source is streamed into
     * the private job directory and is never loaded into the parent heap.
     */
    public CompletableFuture<WorkerResult> executeAsync(WorkerRequest request, Path inputPath) {
        return executeAsync(request, inputPath, null);
    }

    /**
     * Execute using path-backed primary and supplemental payloads.  The
     * supplemental path is used for Factur-X XML validation and is copied as a
     * fixed {@code source.pdf} entry inside the private job directory.
     */
    public CompletableFuture<WorkerResult> executeAsync(
        WorkerRequest request,
        Path inputPath,
        Path sourcePdfPath
    ) {
        if (closed.get()) {
            return CompletableFuture.completedFuture(
                WorkerResult.failed("", "CLIENT_CLOSED", "Worker client is closed."));
        }
        if (!active.compareAndSet(false, true)) {
            return CompletableFuture.completedFuture(
                WorkerResult.failed("", "CLIENT_BUSY", "Worker client already has an active invocation."));
        }
        String requestId = UUID.randomUUID().toString();
        cancellationRequested.set(false);
        try {
            return CompletableFuture.supplyAsync(
                () -> executeReserved(request, requestId, inputPath, sourcePdfPath), executor);
        } catch (RejectedExecutionException exception) {
            active.set(false);
            return CompletableFuture.completedFuture(WorkerResult.failed(
                requestId, "CLIENT_CLOSED", "Worker executor is closed."));
        }
    }

    public WorkerResult execute(WorkerRequest request) {
        return execute(request, null, null);
    }

    /** Execute using a path-backed primary payload without reading it in the parent. */
    public WorkerResult execute(WorkerRequest request, Path inputPath) {
        return execute(request, inputPath, null);
    }

    /** Execute using path-backed primary and supplemental payloads. */
    public WorkerResult execute(WorkerRequest request, Path inputPath, Path sourcePdfPath) {
        if (closed.get()) {
            return WorkerResult.failed("", "CLIENT_CLOSED", "Worker client is closed.");
        }
        if (!active.compareAndSet(false, true)) {
            return WorkerResult.failed("", "CLIENT_BUSY", "Worker client already has an active invocation.");
        }
        String requestId = UUID.randomUUID().toString();
        cancellationRequested.set(false);
        return executeReserved(request, requestId, inputPath, sourcePdfPath);
    }

    private WorkerResult executeReserved(
        WorkerRequest request,
        String requestId,
        Path inputPath,
        Path sourcePdfPath
    ) {
        WorkerPaths.JobDirectory job = null;
        Process process = null;
        LaunchedWorker worker = null;
        try {
            if (request == null) {
                return WorkerResult.failed(requestId, "INVALID_REQUEST", "Worker request is missing.");
            }
            if (cancellationRequested.get() || closed.get()) {
                return new WorkerResult(requestId, WorkerStatus.CANCELLED, new ValidationReport(),
                    List.of(), "CANCELLED", "Worker invocation was cancelled.");
            }
            job = WorkerPaths.createJob();
            byte[] inlineInput = inputPath == null ? request.input() : null;
            byte[] inlineSourcePdf = sourcePdfPath == null ? request.sourcePdf() : null;
            boolean hasSupplementalPdf = sourcePdfPath != null || inlineSourcePdf != null;
            String payloadFile = payloadFileName(request, hasSupplementalPdf);
            if (inputPath == null) {
                WorkerPaths.writePrivateFile(job.path(), payloadFile, inlineInput);
            } else {
                WorkerPaths.copyRegularFileToPrivate(
                    inputPath, job.path(), payloadFile, payloadLimit(request.operation()));
            }
            String sourcePdfFile = null;
            if (sourcePdfPath != null) {
                sourcePdfFile = SUPPLEMENTAL_PDF_FILE;
                WorkerPaths.copyRegularFileToPrivate(
                    sourcePdfPath, job.path(), sourcePdfFile, WorkerProtocol.MAX_SOURCE_BYTES);
            } else if (inlineSourcePdf != null) {
                sourcePdfFile = SUPPLEMENTAL_PDF_FILE;
                WorkerPaths.writePrivateFile(job.path(), sourcePdfFile, inlineSourcePdf);
            }
            WorkerProtocol.writeRequest(job.path(), requestId, request, payloadFile, sourcePdfFile);
            Instant notBefore = Instant.now().minus(START_TIME_TOLERANCE);
            process = startProcess(job.path());
            worker = new LaunchedWorker(process, notBefore);
            activeProcess.set(worker);
            if (cancellationRequested.get() || closed.get()) {
                destroyProcessTree(worker);
            }
            CompletableFuture<String> stderr = drainStderr(process.getErrorStream());

            boolean finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                destroyProcessTree(worker);
                return new WorkerResult(requestId, WorkerStatus.TIMEOUT, new ValidationReport(),
                    List.of(), "TIMEOUT", "Worker did not finish before its deadline.");
            }
            int exitCode = process.exitValue();
            if (cancellationRequested.get() || closed.get()) {
                return new WorkerResult(requestId, WorkerStatus.CANCELLED, new ValidationReport(),
                    List.of(), "CANCELLED", "Worker invocation was cancelled.");
            }
            if (!WorkerProtocol.hasResponseFiles(job.path())) {
                String exited = workerExitedMessage(exitCode, stderrHead(stderr));
                if (desktopSelfWorker.get()) {
                    exited += " If this keeps happening, " + Character.toLowerCase(
                        NATIVE_COMPONENT_HINT.charAt(0)) + NATIVE_COMPONENT_HINT.substring(1);
                }
                return WorkerResult.failed(requestId, "WORKER_EXITED", exited);
            }
            WorkerProtocol.ResponseFile response;
            try {
                response = WorkerProtocol.readVerifiedResponse(job.path());
            } catch (Exception exception) {
                return WorkerResult.failed(requestId, "CORRUPT_RESPONSE",
                    "Worker response could not be verified: " + safeMessage(exception));
            }
            if (!requestId.equals(response.requestId)) {
                return WorkerResult.failed(requestId, "CORRUPT_RESPONSE", "Worker response request id mismatch.");
            }
            if (response.status == WorkerStatus.SUCCESS && exitCode != InvoiceWorkerMain.EXIT_SUCCESS) {
                return WorkerResult.failed(requestId, "INVALID_EXIT", "Worker returned success with exit code " + exitCode + ".");
            }
            List<WorkerOutput> outputs = response.status == WorkerStatus.SUCCESS
                ? readOutputs(job.path(), response.outputs)
                : List.of();
            return new WorkerResult(requestId, response.status, response.validationReport,
                outputs, response.errorCode, response.message);
        } catch (InterruptedIOException exception) {
            Thread.currentThread().interrupt();
            if (worker != null) {
                destroyProcessTree(worker);
            }
            return new WorkerResult(requestId, WorkerStatus.CANCELLED, new ValidationReport(),
                List.of(), "CANCELLED", "Worker invocation was interrupted.");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            if (worker != null) {
                destroyProcessTree(worker);
            }
            return new WorkerResult(requestId, WorkerStatus.CANCELLED, new ValidationReport(),
                List.of(), "CANCELLED", "Worker invocation was interrupted.");
        } catch (Exception exception) {
            if (worker != null) {
                destroyProcessTree(worker);
            }
            return WorkerResult.failed(requestId, "WORKER_START_FAILED", safeMessage(exception));
        } finally {
            // A cancelled or closing caller arrives here interrupted. The waits below must still
            // wait, or the job directory, a private copy of the invoice, would be left behind:
            // clear the flag for the clean-up and restore it afterwards.
            boolean interrupted = Thread.interrupted();
            try {
                activeProcess.compareAndSet(worker, null);
                if (worker != null && !processTreeDead(worker)) {
                    destroyProcessTree(worker);
                }
                if (worker == null || processTreeDead(worker)) {
                    WorkerPaths.cleanup(job);
                }
            } finally {
                active.set(false);
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }

    /**
     * Deletes worker job directories that an earlier run left behind (after a crash, say); see
     * {@link WorkerPaths#sweepStaleJobs}. Does file work, so call it off the JavaFX thread.
     */
    public static void sweepStaleJobs() {
        WorkerPaths.sweepStaleJobs(WorkerPaths.STALE_JOB_AGE, Instant.now());
    }

    /** Cancel the active worker, killing descendants before the root process. */
    public void cancel() {
        cancellationRequested.set(true);
        LaunchedWorker worker = activeProcess.get();
        if (worker != null) {
            destroyProcessTree(worker);
        }
    }

    /**
     * Cancels the active call and returns once it has ended, which deletes its job directory (a
     * private copy of the invoice), or after {@link #CLOSE_CLEANUP_WAIT}. The native window exits
     * its process as soon as this returns, so the call must not be left to clean up afterwards.
     */
    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            cancel();
            if (!executor.shutdownNow().isEmpty()) {
                active.set(false); // The reserved call was still queued: it never started.
            }
            awaitIdle(CLOSE_CLEANUP_WAIT);
        }
    }

    private void awaitIdle(Duration limit) {
        long deadline = System.nanoTime() + limit.toNanos();
        while (active.get() && System.nanoTime() < deadline) {
            try {
                Thread.sleep(10);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private Process startProcess(Path jobDirectory) throws IOException {
        if (commandStrategy != null) {
            return start(commandStrategy.command(jobDirectory), jobDirectory);
        }
        NativeWorker nativeWorker = workerSelection.get();
        desktopSelfWorker.set(nativeWorker != null && nativeWorker.desktopSelf());
        if (nativeWorker != null) {
            // A native worker that cannot start is an error for the user, never a reason to
            // switch to a JVM: the native desktop has none, and an explicitly chosen worker
            // (tests, diagnostics) must be the one that runs.
            try {
                return start(withJob(List.of(nativeWorker.executable().toString())), jobDirectory);
            } catch (IOException exception) {
                if (nativeWorker.desktopSelf()) {
                    throw new IOException(nativeComponentStartFailure(exception), exception);
                }
                throw exception;
            }
        }
        if (NativeWorkerRuntime.isNativeImage()) {
            // The native desktop is its own worker; with no known executable there is no JVM to fall back on.
            desktopSelfWorker.set(true);
            throw new IOException(nativeComponentStartFailure(
                new IOException("its own executable path is unknown")));
        }
        return start(withJob(defaultCommandPrefix()), jobDirectory);
    }

    /** The user-facing message for a native desktop whose own executable could not start as the worker. */
    static String nativeComponentStartFailure(Exception cause) {
        return "The native component of Fakt-utils could not start (" + safeMessage(cause) + "). "
            + NATIVE_COMPONENT_HINT;
    }

    /**
     * The worker's job is its working directory, which {@link #start} sets to the job directory.
     * A path in the command line would reach a Windows child through the ANSI code page, which
     * turns characters it lacks (Vietnamese letters in a profile name, say) into '?'; the working
     * directory is passed as UTF-16 and arrives intact.
     */
    private static List<String> withJob(List<String> prefix) {
        List<String> command = new ArrayList<>(prefix);
        command.add("--job");
        command.add(".");
        return command;
    }

    private Process start(List<String> command, Path jobDirectory) throws IOException {
        if (command.isEmpty() || command.getFirst().isBlank()) {
            throw new IOException("Worker runtime unsupported: command executable is missing.");
        }
        boolean explicitPath = command.getFirst().contains("\\")
            || command.getFirst().contains("/")
            || Path.of(command.getFirst()).isAbsolute();
        if (explicitPath && !Files.isRegularFile(Path.of(command.getFirst()), LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Worker runtime unsupported: command executable is missing: "
                + command.getFirst());
        }

        ProcessBuilder builder = new ProcessBuilder(command);
        // Anything a library writes relative to the working directory (the native
        // worker's FOP font cache, for one) stays in the private job directory and
        // is deleted with it, instead of landing wherever the desktop was started.
        builder.directory(jobDirectory.toFile());
        sanitizeEnvironment(builder.environment());
        builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        builder.redirectError(ProcessBuilder.Redirect.PIPE);
        return builder.start();
    }

    /**
     * A native worker executable: one named by {@code peppolutils.worker.nativeExecutable}, or,
     * when {@code desktopSelf} is set, the native desktop's own executable, which is both
     * window and worker.
     */
    record NativeWorker(Path executable, boolean desktopSelf) {
    }

    /**
     * The native worker for this run, or {@code null} when the JVM worker is the right choice:
     * an explicit {@code peppolutils.worker.nativeExecutable} wins (tests, diagnostics),
     * otherwise a native-image desktop is its own worker. A {@code java -jar} run has neither
     * and uses the JVM.
     */
    private static NativeWorker currentNativeWorker() {
        return selectNativeWorker(System.getProperty(NATIVE_EXECUTABLE_PROPERTY, ""),
            NativeWorkerRuntime.isNativeImage(), currentProcessExecutable());
    }

    /** Pure core of {@link #currentNativeWorker()}. */
    static NativeWorker selectNativeWorker(String configured, boolean nativeImage, Path self) {
        String explicit = configured == null ? "" : configured.trim();
        if (!explicit.isEmpty()) {
            return new NativeWorker(Path.of(explicit).toAbsolutePath().normalize(), false);
        }
        if (nativeImage && self != null) {
            return new NativeWorker(self, true);
        }
        return null;
    }

    private static Path currentProcessExecutable() {
        String command = ProcessHandle.current().info().command().orElse("").trim();
        if (command.isBlank()) {
            return null;
        }
        try {
            return Path.of(command).toAbsolutePath().normalize();
        } catch (RuntimeException exception) {
            return null;
        }
    }

    /** The JVM worker command prefix: this runtime's java. */
    static List<String> defaultCommandPrefix() throws IOException {
        Path executable = javaExecutable();
        if (!Files.isRegularFile(executable, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Worker runtime unsupported: Java executable is missing: " + executable);
        }
        return List.of(
            executable.toString(),
            "-Xms16m",
            "-Xmx512m",
            "-XX:+ExitOnOutOfMemoryError",
            "-Djava.awt.headless=true",
            "-cp",
            workerClasspath(),
            InvoiceWorkerMain.class.getName());
    }

    /**
     * This process's class path with every entry made absolute, because the
     * worker runs in its job directory ({@code java -jar app.jar} records a
     * relative entry), plus this class's code source when it is missing.
     */
    static String workerClasspath() {
        String classPath = absoluteClasspath(System.getProperty("java.class.path", ""));
        try {
            Path codeSource = Path.of(InvoiceWorkerClient.class.getProtectionDomain()
                .getCodeSource().getLocation().toURI()).toAbsolutePath().normalize();
            String source = codeSource.toString();
            if (classPath.isBlank()) {
                return source;
            }
            String separator = System.getProperty("path.separator");
            boolean included = List.of(classPath.split(java.util.regex.Pattern.quote(separator)))
                .stream().map(value -> Path.of(value).toAbsolutePath().normalize().toString())
                .anyMatch(source::equals);
            return included ? classPath : classPath + separator + source;
        } catch (URISyntaxException | RuntimeException exception) {
            return classPath;
        }
    }

    /** Resolve each entry against the current directory; File keeps a "lib/*" wildcard intact. */
    static String absoluteClasspath(String classPath) {
        String separator = System.getProperty("path.separator");
        return Arrays.stream(classPath.trim().split(java.util.regex.Pattern.quote(separator)))
            .filter(entry -> !entry.isBlank())
            .map(entry -> new File(entry).getAbsolutePath())
            .collect(Collectors.joining(separator));
    }

    static Path javaExecutable() {
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        return Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java");
    }

    static void sanitizeEnvironment(Map<String, String> environment) {
        environment.entrySet().removeIf(entry -> !isAllowedEnvironmentVariable(entry.getKey()));
    }

    static boolean isAllowedEnvironmentVariable(String name) {
        String normalized = name == null ? "" : name.toUpperCase(Locale.ROOT);
        return WORKER_ENVIRONMENT_ALLOWLIST.contains(normalized);
    }

    /** A started worker and the earliest time a process of its tree can have started. */
    record LaunchedWorker(Process process, Instant notBefore) {
    }

    static boolean destroyProcessTree(LaunchedWorker worker) {
        if (worker == null) {
            return true;
        }
        Process process = worker.process();
        ProcessHandle root = process.toHandle();
        List<ProcessHandle> descendants = workerDescendants(worker);
        descendants.stream().sorted((left, right) -> Long.compare(
                right.pid(), left.pid()))
            .forEach(handle -> destroyHandle(handle));
        destroyHandle(root);
        if (waitForProcessTreeTermination(process, descendants, PROCESS_KILL_GRACE)) {
            return true;
        }
        descendants.forEach(handle -> {
            if (handle.isAlive()) {
                handle.destroyForcibly();
            }
        });
        process.destroyForcibly();
        return waitForProcessTreeTermination(process, descendants, PROCESS_KILL_GRACE);
    }

    /**
     * The worker's descendants. Windows records only a parent PID for each process, and once
     * the worker has exited, {@link ProcessHandle#descendants()} no longer knows when it started:
     * it then also returns older, unrelated processes whose long-gone parent had the PID the
     * worker reused, up to this process and the processes that started it. Only a process that
     * started with or after the worker, and is neither this process nor one of its ancestors,
     * belongs to the worker's tree.
     */
    static List<ProcessHandle> workerDescendants(LaunchedWorker worker) {
        Set<Long> ownLine = new HashSet<>();
        for (Optional<ProcessHandle> handle = Optional.of(ProcessHandle.current());
                handle.isPresent() && ownLine.add(handle.get().pid());
                handle = handle.get().parent()) {
            // Collects this process and its ancestors.
        }
        return worker.process().toHandle().descendants()
            .filter(handle -> !ownLine.contains(handle.pid()))
            .filter(handle -> handle.info().startInstant()
                .map(start -> !start.isBefore(worker.notBefore()))
                .orElse(false))
            .toList();
    }

    private static boolean processTreeDead(LaunchedWorker worker) {
        Process process = worker == null ? null : worker.process();
        if (process == null || process.isAlive()) {
            return process == null;
        }
        try {
            return workerDescendants(worker).stream().noneMatch(ProcessHandle::isAlive);
        } catch (RuntimeException exception) {
            return false;
        }
    }

    private static boolean waitForProcessTreeTermination(
        Process process,
        List<ProcessHandle> descendants,
        Duration grace) {
        long deadline = System.nanoTime() + grace.toNanos();
        while (System.nanoTime() < deadline) {
            if (!process.isAlive() && descendants.stream().noneMatch(ProcessHandle::isAlive)) {
                return true;
            }
            try {
                Thread.sleep(25);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return !process.isAlive() && descendants.stream().noneMatch(ProcessHandle::isAlive);
    }

    private static void destroyHandle(ProcessHandle handle) {
        if (handle.isAlive()) {
            handle.destroy();
        }
    }

    private static List<WorkerOutput> readOutputs(Path root, List<WorkerProtocol.OutputMetadata> metadata)
            throws IOException {
        if (metadata.size() > WorkerProtocol.MAX_OUTPUTS) {
            throw new WorkerProtocolException("CORRUPT_RESPONSE", "Worker returned too many outputs.");
        }
        long totalBytes = 0;
        for (WorkerProtocol.OutputMetadata item : metadata) {
            if (item.size < 0 || item.size > WorkerProtocol.MAX_OUTPUT_BYTES
                || item.size > WorkerProtocol.MAX_TOTAL_OUTPUT_BYTES - totalBytes) {
                throw new WorkerProtocolException("CORRUPT_RESPONSE",
                    "Worker outputs exceed the aggregate output limit.");
            }
            totalBytes += item.size;
        }
        List<WorkerOutput> outputs = new ArrayList<>();
        for (WorkerProtocol.OutputMetadata item : metadata) {
            byte[] bytes = WorkerPaths.readRegularFileBytes(root, item.file,
                WorkerProtocol.MAX_OUTPUT_BYTES, "output");
            if (bytes.length != item.size) {
                throw new WorkerProtocolException("CORRUPT_RESPONSE", "Worker output size does not match metadata.");
            }
            if (!WorkerProtocol.sha256(bytes).equalsIgnoreCase(item.sha256)) {
                throw new WorkerProtocolException("CORRUPT_RESPONSE", "Worker output digest does not match metadata.");
            }
            outputs.add(new WorkerOutput(
                item.name,
                item.kind,
                bytes,
                item.validationReport));
        }
        return List.copyOf(outputs);
    }

    static String payloadFileName(WorkerRequest request, boolean hasSupplementalPdf) {
        String name = request.sourceName();
        boolean reserved = name.equalsIgnoreCase("request.json")
            || name.equalsIgnoreCase("response.json")
            || name.equalsIgnoreCase("response.meta")
            || (hasSupplementalPdf && name.equalsIgnoreCase("source.pdf"));
        return reserved ? "input-" + name : name;
    }

    private static long payloadLimit(WorkerOperation operation) {
        return operation == WorkerOperation.INSPECT_PDF
            || operation == WorkerOperation.VALIDATE_PDF
            ? WorkerProtocol.MAX_SOURCE_BYTES
            : WorkerProtocol.MAX_XML_BYTES;
    }

    /**
     * Drain the worker's stderr so it cannot block, keeping only its first
     * bytes. They are read only to name the error of a worker that exited
     * without a response; stderr never becomes IPC.
     */
    private static CompletableFuture<String> drainStderr(InputStream stream) {
        CompletableFuture<String> head = new CompletableFuture<>();
        Thread.ofVirtual().start(() -> {
            ByteArrayOutputStream kept = new ByteArrayOutputStream();
            try (InputStream input = stream) {
                byte[] buffer = new byte[4096];
                long total = 0;
                int read;
                while ((read = input.read(buffer)) >= 0) {
                    kept.write(buffer, 0, (int) Math.min(read, Math.max(0, STDERR_KEEP_LIMIT - kept.size())));
                    total += read;
                    if (total >= STDERR_RETAINED_CHARS) {
                        while (input.read(buffer) >= 0) {
                            // Continue draining so the worker cannot block on stderr.
                        }
                        break;
                    }
                }
            } catch (IOException ignored) {
                // Diagnostics are deliberately bounded and best effort.
            } finally {
                head.complete(kept.toString(StandardCharsets.UTF_8));
            }
        });
        return head;
    }

    private static String stderrHead(CompletableFuture<String> stderr) {
        try {
            return stderr.get(STDERR_WAIT.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return "";
        } catch (ExecutionException | TimeoutException exception) {
            return "";
        }
    }

    /**
     * Describe a worker that exited without writing a response: its exit code
     * and, when stderr names one, the Java error or exception class. Only the
     * class name is kept, because a message may quote invoice content.
     */
    static String workerExitedMessage(int exitCode, String stderr) {
        StringBuilder message = new StringBuilder("The worker stopped without a result (exit code ")
            .append(exitCode);
        if (exitCode < 0) {
            message.append(String.format(Locale.ROOT, ", 0x%08X", exitCode));
        }
        Matcher throwable = THROWABLE_NAME.matcher(stderr == null ? "" : stderr);
        if (throwable.find()) {
            message.append(", ").append(throwable.group(1));
        }
        return message.append(").").toString();
    }

    private static String safeMessage(Exception exception) {
        String message = exception.getMessage();
        if (message == null || message.isBlank()) {
            return exception.getClass().getSimpleName();
        }
        return message.length() > WorkerProtocol.MAX_STRING_LENGTH
            ? message.substring(0, WorkerProtocol.MAX_STRING_LENGTH)
            : message;
    }
}
