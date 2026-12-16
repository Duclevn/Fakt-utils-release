package com.facturxutils.desktop.worker;

import com.facturxutils.desktop.DesktopFileSecurity;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Canonical, owner-private job-directory boundary shared by parent and worker. */
final class WorkerPaths {
    private static final String JOBS_DIRECTORY = "worker-jobs";
    private static final int CLEANUP_ATTEMPTS = 8;
    private static final Duration CLEANUP_DELAY = Duration.ofMillis(25);

    private WorkerPaths() {
    }

    /** Age after which the start-up sweep deletes a job directory; a worker call lasts minutes. */
    static final Duration STALE_JOB_AGE = Duration.ofHours(1);

    static Path configuredJobsRoot() {
        String configured = System.getProperty("peppolutils.worker.jobsDir", "").strip();
        Path root = configured.isEmpty()
            ? Path.of(System.getProperty("user.home", "."), ".peppol-utils", JOBS_DIRECTORY)
            : Path.of(configured);
        return root.toAbsolutePath().normalize();
    }

    static Path defaultJobsRoot() throws IOException {
        Path root = configuredJobsRoot();
        rejectSymlink(root);
        Files.createDirectories(root);
        restrict(root, true);
        Path realRoot = root.toRealPath(LinkOption.NOFOLLOW_LINKS);
        rejectSymlink(realRoot);
        return realRoot;
    }

    static JobDirectory createJob() throws IOException {
        Path jobsRoot = defaultJobsRoot();
        Path job = jobsRoot.resolve("job-" + UUID.randomUUID()).normalize();
        if (!job.startsWith(jobsRoot) || Files.exists(job, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Could not allocate an isolated worker job directory.");
        }
        Files.createDirectory(job);
        try {
            restrict(job, true);
        } catch (IOException exception) {
            deleteTree(job);
            throw exception;
        }
        return new JobDirectory(job);
    }

    static Path canonicalJobRoot(Path root) throws IOException {
        if (root == null) {
            throw new WorkerProtocolException("INVALID_JOB", "Worker job directory is missing.");
        }
        Path candidate = root.toAbsolutePath().normalize();
        rejectSymlink(candidate);
        if (!Files.isDirectory(candidate, LinkOption.NOFOLLOW_LINKS)) {
            throw new WorkerProtocolException("INVALID_JOB", "Worker job directory is not a directory.");
        }
        Path real = candidate.toRealPath(LinkOption.NOFOLLOW_LINKS);
        rejectSymlink(real);
        requireOwnerPrivate(real);
        return real;
    }

    static Path resolveRegularFile(Path root, String name, long maxBytes, String field)
            throws IOException {
        Path canonicalRoot = canonicalJobRoot(root);
        requireSingleEntryName(name, field);
        Path path = canonicalRoot.resolve(name).normalize();
        if (!path.startsWith(canonicalRoot) || Files.isSymbolicLink(path)
            || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new WorkerProtocolException("INVALID_PATH", field + " is not a regular private file.");
        }
        if (Files.size(path) > maxBytes) {
            throw new WorkerProtocolException("PAYLOAD_TOO_LARGE", field + " exceeds the worker payload limit.");
        }
        return path;
    }

    /** Read one private file once, with a hard cap and a final size consistency check. */
    static byte[] readRegularFileBytes(Path root, String name, long maxBytes, String field)
            throws IOException {
        Path path = resolveRegularFile(root, name, maxBytes, field);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(
            (int) Math.min(Math.max(Files.size(path), 0L), 64L * 1024L));
        try (InputStream input = Files.newInputStream(path)) {
            byte[] buffer = new byte[64 * 1024];
            long total = 0;
            int read;
            while ((read = input.read(buffer)) >= 0) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedIOException("Worker file read was interrupted.");
                }
                if (read == 0) {
                    continue;
                }
                total += read;
                if (total > maxBytes) {
                    throw new WorkerProtocolException("PAYLOAD_TOO_LARGE",
                        field + " exceeds the worker payload limit.");
                }
                bytes.write(buffer, 0, read);
            }
        }
        byte[] result = bytes.toByteArray();
        if (Files.size(path) != result.length) {
            throw new WorkerProtocolException("FILE_CHANGED", field + " changed while it was read.");
        }
        return result;
    }

    static void requireSingleEntryName(String value, String field) {
        String name = value == null ? "" : value;
        if (name.isBlank() || name.length() > 255 || name.indexOf('\0') >= 0
            || name.equals(".") || name.equals("..")
            || name.contains("/") || name.contains("\\")
            || name.contains(":") || Path.of(name).isAbsolute()) {
            throw new IllegalArgumentException(field + " must be one relative file name without separators.");
        }
    }

    static Path writePrivateFile(Path root, String name, byte[] bytes) throws IOException {
        requireSingleEntryName(name, "file");
        Path canonicalRoot = canonicalJobRoot(root);
        Path target = canonicalRoot.resolve(name).normalize();
        if (!target.startsWith(canonicalRoot) || Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Worker file target already exists or escapes the job directory.");
        }
        Files.write(target, Objects.requireNonNull(bytes, "bytes"));
        restrict(target, false);
        return target;
    }

    /**
     * Stream a user-selected regular file into the private job directory without
     * materializing the source in the parent heap.  The source is checked before
     * and after the copy so a concurrent replacement cannot silently change the
     * bytes handed to the worker.
     */
    static Path copyRegularFileToPrivate(
        Path source,
        Path root,
        String name,
        long maxBytes
    ) throws IOException {
        requireSingleEntryName(name, "file");
        if (source == null) {
            throw new IOException("Worker source file is missing.");
        }
        Path sourcePath = source.toAbsolutePath().normalize();
        rejectSymlink(sourcePath);
        BasicFileAttributes before = Files.readAttributes(
            sourcePath, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!before.isRegularFile() || before.isSymbolicLink()) {
            throw new WorkerProtocolException("INVALID_PATH", "Worker source is not a regular file.");
        }
        if (before.size() > maxBytes) {
            throw new WorkerProtocolException("PAYLOAD_TOO_LARGE",
                "Worker source exceeds the payload limit.");
        }

        Path canonicalRoot = canonicalJobRoot(root);
        Path target = canonicalRoot.resolve(name).normalize();
        if (!target.startsWith(canonicalRoot) || Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Worker file target already exists or escapes the job directory.");
        }
        Path temporary = canonicalRoot.resolve(".copy-" + UUID.randomUUID()).normalize();
        try (InputStream input = Files.newInputStream(sourcePath, LinkOption.NOFOLLOW_LINKS);
             var output = Files.newOutputStream(temporary, StandardOpenOption.CREATE_NEW,
                 StandardOpenOption.WRITE)) {
            byte[] buffer = new byte[64 * 1024];
            long total = 0;
            int read;
            while ((read = input.read(buffer)) >= 0) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedIOException("Worker source copy was interrupted.");
                }
                if (read == 0) {
                    continue;
                }
                total += read;
                if (total > maxBytes) {
                    throw new WorkerProtocolException("PAYLOAD_TOO_LARGE",
                        "Worker source exceeds the payload limit.");
                }
                output.write(buffer, 0, read);
            }
            output.flush();
            BasicFileAttributes after = Files.readAttributes(
                sourcePath, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!sameSnapshot(before, after) || total != after.size()) {
                throw new WorkerProtocolException("FILE_CHANGED",
                    "Worker source changed while it was copied.");
            }
        } catch (IOException | RuntimeException exception) {
            Files.deleteIfExists(temporary);
            throw exception;
        }
        moveAtomically(temporary, target);
        return target;
    }

    static Path outputPath(Path root, String name) throws IOException {
        requireSingleEntryName(name, "output");
        Path canonicalRoot = canonicalJobRoot(root);
        Path target = canonicalRoot.resolve(name).normalize();
        if (!target.startsWith(canonicalRoot) || Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Worker output target already exists or escapes the job directory.");
        }
        return target;
    }

    static void moveAtomically(Path temporary, Path target) throws IOException {
        if (!temporary.toAbsolutePath().normalize().getParent()
            .equals(target.toAbsolutePath().normalize().getParent())) {
            throw new IOException("Worker atomic move must remain in one directory.");
        }
        try {
            Files.move(temporary, target, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(temporary, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        restrict(target, false);
    }

    /**
     * Deletes the job directories that a crash, a power cut or a worker that could not be stopped
     * left behind: each {@code job-*} directory directly under the jobs root that has not changed
     * for {@code maxAge}. Each one holds a private copy of an invoice. Best effort: a directory
     * that cannot be deleted stays, links and other reparse points are never followed, and a
     * missing jobs root is not created. Returns the number of directories deleted.
     */
    static int sweepStaleJobs(Duration maxAge, Instant now) {
        Path root;
        try {
            Path configured = configuredJobsRoot();
            if (!Files.isDirectory(configured, LinkOption.NOFOLLOW_LINKS)) {
                return 0;
            }
            rejectSymlink(configured);
            root = configured.toRealPath(LinkOption.NOFOLLOW_LINKS);
        } catch (IOException | RuntimeException exception) {
            return 0;
        }
        Instant cutoff = now.minus(maxAge);
        int deleted = 0;
        try (DirectoryStream<Path> jobs = Files.newDirectoryStream(root, "job-*")) {
            for (Path job : jobs) {
                try {
                    BasicFileAttributes attributes =
                        Files.readAttributes(job, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                    if (!attributes.isDirectory() || attributes.isOther() || attributes.isSymbolicLink()
                        || attributes.lastModifiedTime().toInstant().isAfter(cutoff)) {
                        continue;
                    }
                    deleteTree(job);
                    deleted++;
                } catch (IOException | RuntimeException exception) {
                    // A directory in use or not deletable stays for the next start.
                }
            }
        } catch (IOException | RuntimeException exception) {
            // An unreadable jobs root: nothing to sweep.
        }
        return deleted;
    }

    static void cleanup(JobDirectory job) {
        if (job == null) {
            return;
        }
        for (int attempt = 0; attempt < CLEANUP_ATTEMPTS; attempt++) {
            try {
                deleteTree(job.path());
                return;
            } catch (IOException exception) {
                try {
                    Thread.sleep(CLEANUP_DELAY.toMillis());
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    static void deleteTree(Path root) throws IOException {
        if (root == null || !Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        rejectSymlink(root);
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.deleteIfExists(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path directory, IOException exception)
                    throws IOException {
                if (exception != null) {
                    throw exception;
                }
                Files.deleteIfExists(directory);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void rejectSymlink(Path path) throws IOException {
        Path absolute = path.toAbsolutePath().normalize();
        Path current = absolute.getRoot();
        if (current == null) {
            current = Path.of("");
        }
        for (Path part : absolute) {
            current = current == null ? part : current.resolve(part);
            if (Files.isSymbolicLink(current)) {
                throw new IOException("Symbolic links are not allowed in worker job paths: " + path);
            }
        }
    }

    private static boolean sameSnapshot(BasicFileAttributes before, BasicFileAttributes after) {
        return before.isRegularFile()
            && after.isRegularFile()
            && before.size() == after.size()
            && before.lastModifiedTime().equals(after.lastModifiedTime())
            && Objects.equals(before.fileKey(), after.fileKey());
    }

    private static void restrict(Path path, boolean directory) throws IOException {
        if (!hasOwnerSecurityView(path)) {
            return;
        }
        if (!DesktopFileSecurity.restrictToOwner(path, directory)
            || !DesktopFileSecurity.isOwnerOnly(path, directory)) {
            throw new IOException("Worker job state could not be restricted to the current user: " + path);
        }
    }

    private static void requireOwnerPrivate(Path path) throws IOException {
        if (hasOwnerSecurityView(path) && !DesktopFileSecurity.isOwnerOnly(path, true)) {
            throw new WorkerProtocolException("INSECURE_JOB",
                "Worker job directory is not private to the current user.");
        }
    }

    private static boolean hasOwnerSecurityView(Path path) {
        return Files.getFileAttributeView(
                path, java.nio.file.attribute.AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS) != null
            || Files.getFileAttributeView(
                path, java.nio.file.attribute.PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS) != null;
    }

    record JobDirectory(Path path) {
        JobDirectory {
            path = path.toAbsolutePath().normalize();
        }
    }
}
