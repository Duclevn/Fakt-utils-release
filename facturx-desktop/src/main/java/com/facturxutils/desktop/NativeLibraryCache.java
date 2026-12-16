package com.facturxutils.desktop;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/** Owner-private, content-addressed extraction of bundled JavaFX natives. */
final class NativeLibraryCache {
    private static final String CACHE_DIRECTORY = "peppol-utils";
    private static final String CACHE_SCOPE_DIRECTORY = "native-cache";
    private static final String VERIFIED_INDEX_DIRECTORY = ".verified-index";
    private static final String VERIFIED_INDEX_VERSION = "1";
    private static final long MAX_VERIFIED_INDEX_BYTES = 1_048_576L;
    private static final int MAX_RETAINED_ARTIFACTS = 4;
    static final String CACHE_ROOT_PROPERTY = "peppolutils.native.cacheRoot";
    private static final AtomicLong FULL_DIGEST_OPERATIONS = new AtomicLong();
    private static final AtomicReference<UsageLease> ACTIVE_USAGE_LEASE = new AtomicReference<>();

    private record UsageLease(FileChannel channel, FileLock lock, Path marker) implements AutoCloseable {
        @Override
        public void close() throws IOException {
            try {
                lock.release();
            } finally {
                channel.close();
            }
        }
    }

    private record FileMetadata(long size, long modifiedMillis, String fileKey) {
    }

    private NativeLibraryCache() {
    }

    static void resetFullDigestOperationsForTests() {
        FULL_DIGEST_OPERATIONS.set(0);
    }

    static long fullDigestOperationsForTests() {
        return FULL_DIGEST_OPERATIONS.get();
    }

    static Path extract(Path applicationJar, String platform, String resourcePrefix)
            throws IOException {
        Path extracted = extractInternal(applicationJar, platform, resourcePrefix);
        if (extracted != null) {
            pruneCacheBestEffort(extracted);
        }
        return extracted;
    }

    /**
     * Retain an owner-private per-process lock for the native directory while
     * the relaunched desktop JVM is alive.  The lock file is intentionally
     * unique per process, so multiple app instances can use the same artifact;
     * pruning skips an artifact whenever any of those locks is held.
     */
    static boolean retainUsageLock(Path nativeDirectory) {
        if (ACTIVE_USAGE_LEASE.get() != null) {
            return true;
        }
        try {
            Path directory = validateNativeDirectory(nativeDirectory);
            Path artifactDirectory = directory.getParent();
            if (artifactDirectory == null) {
                return false;
            }
            long pid = ProcessHandle.current().pid();
            // Pruning operates at the artifact-directory level, so the
            // process-lifetime lock must live beside the extraction lock
            // rather than inside the platform subdirectory.
            Path marker = artifactDirectory.resolve(
                ".in-use-" + pid + "-" + UUID.randomUUID() + ".lock");
            rejectSymbolicLink(marker);
            FileChannel channel;
            try {
                channel = FileChannel.open(
                    marker,
                    StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE);
            } catch (IOException | RuntimeException failure) {
                return leaveUncertainUsageMarker(artifactDirectory, pid);
            }
            try {
                DesktopFileSecurity.restrictToOwner(marker, false);
                FileLock lock = channel.lock();
                UsageLease lease = new UsageLease(channel, lock, marker);
                if (!ACTIVE_USAGE_LEASE.compareAndSet(null, lease)) {
                    lease.close();
                    Files.deleteIfExists(marker);
                    return true;
                }
                Runtime.getRuntime().addShutdownHook(new Thread(
                    NativeLibraryCache::releaseUsageLock, "peppol-utils-native-cache-lock"));
                return true;
            } catch (IOException | RuntimeException failure) {
                boolean retained = leaveUncertainUsageMarker(artifactDirectory, pid);
                try {
                    channel.close();
                } catch (IOException ignored) {
                    // The uncertainty marker, when created, remains the
                    // fail-closed retention signal.
                }
                // The explicit uncertainty marker is never removed by pruning.
                // This keeps an active artifact safe when the platform cannot
                // establish a reliable advisory lock.
                return retained;
            }
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }

    static void releaseUsageLockForTests() {
        releaseUsageLock();
    }

    static void releaseUsageLock() {
        UsageLease lease = ACTIVE_USAGE_LEASE.getAndSet(null);
        if (lease == null) {
            return;
        }
        try {
            lease.close();
            Files.deleteIfExists(lease.marker());
        } catch (IOException ignored) {
            // The operating system releases the lock at process exit.
        }
    }

    private static Path validateNativeDirectory(Path nativeDirectory) throws IOException {
        if (nativeDirectory == null) {
            throw new IOException("Native directory is required.");
        }
        Path directory = nativeDirectory.toAbsolutePath().normalize();
        Path cacheRoot = cacheRoot().toAbsolutePath().normalize();
        Path artifact = directory.getParent();
        Path scopedRoot = artifact == null ? null : artifact.getParent();
        Path scopedParent = scopedRoot == null ? null : scopedRoot.getParent();
        String artifactName = artifact == null || artifact.getFileName() == null
            ? ""
            : artifact.getFileName().toString();
        if (artifact == null
            || scopedRoot == null
            || scopedParent == null
            || !scopedRoot.startsWith(cacheRoot)
            || !scopedParent.equals(cacheRoot)
            || !artifactName.matches("[0-9a-f]{64}")
            || !directory.startsWith(artifact)
            || !secureExistingDirectory(scopedRoot)
            || !secureExistingDirectory(artifact)
            || !secureExistingDirectory(directory)) {
            throw new IOException("Native directory is outside the owner-private cache.");
        }
        rejectSymbolicLink(directory.resolve(".complete"));
        if (!Files.isRegularFile(directory.resolve(".complete"), LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Native directory is not complete.");
        }
        return directory;
    }

    private static boolean leaveUncertainUsageMarker(Path artifactDirectory, long pid) {
        Path marker = artifactDirectory.resolve(
            ".in-use-uncertain-" + pid + "-" + UUID.randomUUID() + ".hold");
        try {
            rejectSymbolicLink(marker);
            Files.createFile(marker);
            DesktopFileSecurity.restrictToOwner(marker, false);
            return true;
        } catch (IOException | RuntimeException ignored) {
            // If even the fail-closed marker cannot be created, the original
            // lock file remains and normal pruning will still fail on most
            // platforms when the filesystem reports the uncertainty.
            return Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)
                && !Files.isSymbolicLink(marker);
        }
    }

    private static Path extractInternal(Path applicationJar, String platform, String resourcePrefix)
            throws IOException {
        // The verified index is an owner-private warm-cache hint.  It compares
        // ordinary source/cache metadata before falling back to the complete
        // SHA-256/JAR-entry verification below.  A filesystem attacker able to
        // preserve every recorded size, mtime and file key can evade this hint;
        // such a process already has the owner's write access that this cache
        // boundary intentionally protects.  Any metadata or ownership change
        // falls through to the full verification path.
        Path warmCache = tryWarmCache(applicationJar, platform, resourcePrefix);
        if (warmCache != null) {
            return warmCache;
        }

        String artifactIdentity = sha256(applicationJar);
        Path artifactDirectory = artifactDirectory(artifactIdentity);
        Path nativeDirectory = artifactDirectory.resolve(platform);
        Path readyMarker = nativeDirectory.resolve(".complete");

        try (JarFile jar = new JarFile(applicationJar.toFile())) {
            List<JarEntry> nativeEntries = jar.stream().filter(candidate ->
                !candidate.isDirectory()
                    && candidate.getName().startsWith(resourcePrefix)).toList();
            if (nativeEntries.isEmpty()) {
                return null;
            }

            secureDirectory(artifactDirectory);
            Path lockFile = artifactDirectory.resolve(platform + ".lock");
            rejectSymbolicLink(lockFile);
            try (var channel = java.nio.channels.FileChannel.open(
                lockFile,
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE);
                var ignored = channel.lock()) {
                DesktopFileSecurity.restrictToOwner(lockFile, false);

                if (Files.isRegularFile(readyMarker, LinkOption.NOFOLLOW_LINKS)
                    && cacheMatches(nativeDirectory, artifactIdentity, resourcePrefix,
                        nativeEntries, jar)) {
                    writeWarmIndexBestEffort(
                        applicationJar, platform, resourcePrefix, artifactIdentity,
                        nativeDirectory, nativeEntries, artifactDirectory);
                    return nativeDirectory;
                }

                Path stagingDirectory = artifactDirectory.resolve(
                    platform + ".staging-" + UUID.randomUUID());
                secureDirectory(stagingDirectory);
                try {
                    extractEntries(jar, nativeEntries, resourcePrefix, stagingDirectory);
                    Path stagingMarker = stagingDirectory.resolve(".complete");
                    Files.writeString(
                        stagingMarker,
                        artifactIdentity,
                        StandardOpenOption.CREATE_NEW,
                        StandardOpenOption.WRITE);
                    DesktopFileSecurity.restrictToOwner(stagingMarker, false);

                    if (!Files.exists(nativeDirectory, LinkOption.NOFOLLOW_LINKS)) {
                        moveDirectory(stagingDirectory, nativeDirectory);
                        writeWarmIndexBestEffort(
                            applicationJar, platform, resourcePrefix, artifactIdentity,
                            nativeDirectory, nativeEntries, artifactDirectory);
                        return nativeDirectory;
                    }

                    rejectSymbolicLink(nativeDirectory);
                    if (cacheMatches(nativeDirectory, artifactIdentity, resourcePrefix,
                        nativeEntries, jar)) {
                        deleteTreeBestEffort(stagingDirectory);
                        writeWarmIndexBestEffort(
                            applicationJar, platform, resourcePrefix, artifactIdentity,
                            nativeDirectory, nativeEntries, artifactDirectory);
                        return nativeDirectory;
                    }

                    // Replace a tampered or interrupted cache atomically where the
                    // filesystem permits it. If a previous JVM still has a native
                    // open, use the isolated staging directory for this launch.
                    Path displaced = artifactDirectory.resolve(
                        platform + ".old-" + UUID.randomUUID());
                    try {
                        Files.move(nativeDirectory, displaced, StandardCopyOption.ATOMIC_MOVE);
                        moveDirectory(stagingDirectory, nativeDirectory);
                        deleteTreeBestEffort(displaced);
                        writeWarmIndexBestEffort(
                            applicationJar, platform, resourcePrefix, artifactIdentity,
                            nativeDirectory, nativeEntries, artifactDirectory);
                        return nativeDirectory;
                    } catch (IOException replacementFailure) {
                        deleteTreeBestEffort(displaced);
                        writeWarmIndexBestEffort(
                            applicationJar, platform, resourcePrefix, artifactIdentity,
                            stagingDirectory, nativeEntries, artifactDirectory);
                        return stagingDirectory;
                    }
                } catch (IOException exception) {
                    deleteTreeBestEffort(stagingDirectory);
                    throw exception;
                }
            }
        }
    }

    private static Path artifactDirectory(String artifactIdentity) throws IOException {
        Path cacheRoot = cacheRoot();
        secureDirectory(cacheRoot);
        Path scopedRoot = scopedRoot(cacheRoot);
        secureDirectory(scopedRoot);
        Path artifact = scopedRoot.resolve(artifactIdentity);
        secureDirectory(artifact);
        return artifact;
    }

    private static Path scopedRoot(Path cacheRoot) {
        String userScope = sha256((System.getProperty("user.name", "")
            + "\n" + System.getProperty("user.home", ""))
            .getBytes(StandardCharsets.UTF_8));
        return cacheRoot.resolve(CACHE_SCOPE_DIRECTORY + "-" + userScope);
    }

    private static Path tryWarmCache(Path applicationJar, String platform, String resourcePrefix)
            throws IOException {
        Path source = applicationJar.toAbsolutePath().normalize();
        FileMetadata sourceMetadata = readFileMetadata(source);
        if (sourceMetadata == null) {
            return null;
        }

        Path cacheRoot = cacheRoot();
        secureDirectory(cacheRoot);
        Path scopedRoot = scopedRoot(cacheRoot);
        secureDirectory(scopedRoot);
        Path indexDirectory = scopedRoot.resolve(VERIFIED_INDEX_DIRECTORY);
        if (!Files.exists(indexDirectory, LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        if (!secureExistingDirectory(indexDirectory)) {
            return null;
        }

        Path indexPath = indexDirectory.resolve(sha256(source.toString()
            .getBytes(StandardCharsets.UTF_8)) + ".properties");
        rejectSymbolicLink(indexPath);
        if (!Files.isRegularFile(indexPath, LinkOption.NOFOLLOW_LINKS)
            || !DesktopFileSecurity.isOwnerOnly(indexPath, false)
            || Files.size(indexPath) > MAX_VERIFIED_INDEX_BYTES) {
            return null;
        }

        Properties index = new Properties();
        try (InputStream input = Files.newInputStream(indexPath)) {
            index.load(input);
        } catch (IllegalArgumentException | IOException malformed) {
            return null;
        }
        if (!VERIFIED_INDEX_VERSION.equals(index.getProperty("version"))
            || !source.toString().equals(decode(index.getProperty("applicationPath")))
            || !platform.equals(decode(index.getProperty("platform")))
            || !resourcePrefix.equals(decode(index.getProperty("resourcePrefix")))
            || !metadataEquals(sourceMetadata, parseMetadata(index.getProperty("applicationMetadata")))) {
            return null;
        }

        String artifactIdentity = index.getProperty("artifactIdentity", "");
        if (!artifactIdentity.matches("[0-9a-f]{64}")) {
            return null;
        }
        Path artifactDirectory = scopedRoot.resolve(artifactIdentity).normalize();
        if (!artifactDirectory.startsWith(scopedRoot)
            || !secureExistingDirectory(artifactDirectory)) {
            return null;
        }

        Path lockFile = artifactDirectory.resolve(platform + ".lock");
        rejectSymbolicLink(lockFile);
        try (var channel = java.nio.channels.FileChannel.open(
            lockFile,
            StandardOpenOption.CREATE,
            StandardOpenOption.WRITE);
            var ignored = channel.lock()) {
            DesktopFileSecurity.restrictToOwner(lockFile, false);

            String nativeDirectoryValue = decode(index.getProperty("nativeDirectory"));
            if (nativeDirectoryValue == null) {
                return null;
            }
            Path nativeDirectory;
            try {
                nativeDirectory = Path.of(nativeDirectoryValue).toAbsolutePath().normalize();
            } catch (java.nio.file.InvalidPathException invalidPath) {
                return null;
            }
            if (!nativeDirectory.startsWith(artifactDirectory)
                || !secureExistingDirectory(nativeDirectory)) {
                return null;
            }
            rejectSymbolicLink(nativeDirectory.resolve(".complete"));
            Path readyMarker = nativeDirectory.resolve(".complete");
            if (!Files.isRegularFile(readyMarker, LinkOption.NOFOLLOW_LINKS)
                || !DesktopFileSecurity.isOwnerOnly(readyMarker, false)
                || !artifactIdentity.equals(Files.readString(readyMarker, StandardCharsets.UTF_8).trim())) {
                return null;
            }

            int nativeCount = 0;
            for (String key : index.stringPropertyNames()) {
                if (!key.startsWith("native.")) {
                    continue;
                }
                String relativeValue = decode(key.substring("native.".length()));
                FileMetadata expected = parseMetadata(index.getProperty(key));
                if (relativeValue == null || expected == null) {
                    return null;
                }
                Path cachedFile = nativeDirectory.resolve(relativeValue).normalize();
                if (!cachedFile.startsWith(nativeDirectory)
                    || !cachedFile.getParent().startsWith(nativeDirectory)
                    || !isOwnerOnlyPath(cachedFile.getParent())
                    || !metadataEquals(expected, readFileMetadata(cachedFile))) {
                    return null;
                }
                nativeCount++;
            }
            return nativeCount == 0 ? null : nativeDirectory;
        }
    }

    private static void writeWarmIndexBestEffort(
            Path applicationJar,
            String platform,
            String resourcePrefix,
            String artifactIdentity,
            Path nativeDirectory,
            List<JarEntry> nativeEntries,
            Path artifactDirectory) {
        try {
            Path source = applicationJar.toAbsolutePath().normalize();
            FileMetadata sourceMetadata = readFileMetadata(source);
            if (sourceMetadata == null) {
                return;
            }
            Path cacheRoot = cacheRoot();
            secureDirectory(cacheRoot);
            Path scopedRoot = scopedRoot(cacheRoot);
            secureDirectory(scopedRoot);
            Path indexDirectory = scopedRoot.resolve(VERIFIED_INDEX_DIRECTORY);
            secureDirectory(indexDirectory);
            Path indexPath = indexDirectory.resolve(sha256(source.toString()
                .getBytes(StandardCharsets.UTF_8)) + ".properties");
            rejectSymbolicLink(indexPath);

            Properties index = new Properties();
            index.setProperty("version", VERIFIED_INDEX_VERSION);
            index.setProperty("applicationPath", encode(source.toString()));
            index.setProperty("platform", encode(platform));
            index.setProperty("resourcePrefix", encode(resourcePrefix));
            index.setProperty("applicationMetadata", formatMetadata(sourceMetadata));
            index.setProperty("artifactIdentity", artifactIdentity);
            index.setProperty("nativeDirectory", encode(
                nativeDirectory.toAbsolutePath().normalize().toString()));
            for (JarEntry entry : nativeEntries) {
                String relative = entry.getName().substring(resourcePrefix.length());
                Path cachedFile = nativeDirectory.resolve(relative).normalize();
                if (!cachedFile.startsWith(artifactDirectory)
                    || !cachedFile.startsWith(nativeDirectory)) {
                    return;
                }
                FileMetadata metadata = readFileMetadata(cachedFile);
                if (metadata == null) {
                    return;
                }
                index.setProperty("native." + encode(relative), formatMetadata(metadata));
            }

            Path temporary = indexDirectory.resolve(indexPath.getFileName() + ".tmp-" + UUID.randomUUID());
            rejectSymbolicLink(temporary);
            try (var output = Files.newOutputStream(
                temporary,
                StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE)) {
                index.store(output, "Owner-private native cache verification metadata");
            }
            DesktopFileSecurity.restrictToOwner(temporary, false);
            if (!DesktopFileSecurity.isOwnerOnly(temporary, false)) {
                Files.deleteIfExists(temporary);
                return;
            }
            moveIndex(temporary, indexPath);
        } catch (IOException | RuntimeException ignored) {
            // The index only avoids work on the next launch.  Full verification
            // remains available when it cannot be written or is malformed.
        }
    }

    private static void moveIndex(Path source, Path destination) throws IOException {
        rejectSymbolicLink(destination);
        try {
            Files.move(source, destination,
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(source, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static FileMetadata readFileMetadata(Path file) throws IOException {
        if (Files.isSymbolicLink(file)) {
            return null;
        }
        BasicFileAttributes attributes;
        try {
            attributes = Files.readAttributes(
                file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (IOException exception) {
            return null;
        }
        if (!attributes.isRegularFile()) {
            return null;
        }
        Object fileKey = attributes.fileKey();
        return new FileMetadata(
            attributes.size(),
            attributes.lastModifiedTime().toMillis(),
            fileKey == null ? "" : fileKey.toString());
    }

    private static boolean secureExistingDirectory(Path directory) throws IOException {
        rejectSymbolicLinkAncestors(directory);
        rejectSymbolicLink(directory);
        return Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)
            && DesktopFileSecurity.isOwnerOnly(directory, true);
    }

    private static boolean isOwnerOnlyPath(Path path) throws IOException {
        rejectSymbolicLinkAncestors(path);
        rejectSymbolicLink(path);
        return Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)
            ? DesktopFileSecurity.isOwnerOnly(path, true)
            : DesktopFileSecurity.isOwnerOnly(path, false);
    }

    private static boolean metadataEquals(FileMetadata expected, FileMetadata actual) {
        return expected != null
            && actual != null
            && expected.size() == actual.size()
            && expected.modifiedMillis() == actual.modifiedMillis()
            && expected.fileKey().equals(actual.fileKey());
    }

    private static String formatMetadata(FileMetadata metadata) {
        return metadata.size() + "|" + metadata.modifiedMillis() + "|" + encode(metadata.fileKey());
    }

    private static FileMetadata parseMetadata(String value) {
        if (value == null) {
            return null;
        }
        String[] parts = value.split("\\|", -1);
        if (parts.length != 3) {
            return null;
        }
        try {
            String fileKey = decode(parts[2]);
            return fileKey == null
                ? null
                : new FileMetadata(Long.parseLong(parts[0]), Long.parseLong(parts[1]), fileKey);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static String encode(String value) {
        return value == null ? "" : Base64.getUrlEncoder().withoutPadding().encodeToString(
            value.getBytes(StandardCharsets.UTF_8));
    }

    private static String decode(String value) {
        if (value == null) {
            return null;
        }
        try {
            return new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    /**
     * Resolve a per-user native cache rather than a predictable shared temp
     * directory.  The property is test-only/configuration support; every
     * selected path still passes owner and symlink checks before use.
     */
    static Path cacheRoot() throws IOException {
        String configured = System.getProperty(CACHE_ROOT_PROPERTY, "").trim();
        if (!configured.isEmpty()) {
            Path root = Path.of(configured).toAbsolutePath().normalize();
            rejectSymbolicLinkAncestors(root);
            return root;
        }

        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String userHome = System.getProperty("user.home", "").trim();
        if (userHome.isEmpty()) {
            throw new IOException("Current user home is unavailable for native cache storage.");
        }
        Path base;
        if (os.contains("win")) {
            String localAppData = System.getenv("LOCALAPPDATA");
            base = Path.of(localAppData == null || localAppData.isBlank()
                ? userHome + "\\AppData\\Local" : localAppData);
        } else if (os.contains("mac")) {
            base = Path.of(userHome, "Library", "Caches");
        } else {
            String xdgCacheHome = System.getenv("XDG_CACHE_HOME");
            base = Path.of(xdgCacheHome == null || xdgCacheHome.isBlank()
                ? Path.of(userHome, ".cache").toString() : xdgCacheHome);
        }
        Path root = base.resolve(CACHE_DIRECTORY).resolve(CACHE_SCOPE_DIRECTORY)
            .toAbsolutePath().normalize();
        rejectSymbolicLinkAncestors(root);
        return root;
    }

    private static void secureDirectory(Path directory) throws IOException {
        Path target = directory.toAbsolutePath().normalize();
        rejectSymbolicLinkAncestors(target);
        rejectSymbolicLink(target);
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Native cache path is not a directory: " + target);
            }
        } else {
            Path parent = target.getParent();
            if (parent != null && !Files.exists(parent, LinkOption.NOFOLLOW_LINKS)) {
                secureDirectory(parent);
            }
            Files.createDirectory(target);
        }
        if (!DesktopFileSecurity.restrictToOwner(target, true)
            || !DesktopFileSecurity.isOwnerOnly(target, true)) {
            throw new IOException("Native cache filesystem cannot be made owner-private: " + target);
        }
    }

    private static void extractEntries(
            JarFile jar,
            List<JarEntry> nativeEntries,
            String resourcePrefix,
            Path destinationDirectory) throws IOException {
        for (JarEntry entry : nativeEntries) {
            Path destination = destinationDirectory.resolve(
                entry.getName().substring(resourcePrefix.length())).normalize();
            if (!destination.startsWith(destinationDirectory)) {
                throw new IOException("Invalid native resource path: " + entry.getName());
            }
            Path parent = destination.getParent();
            if (parent != null) {
                secureDirectory(parent);
            }
            rejectSymbolicLink(destination);
            try (InputStream input = jar.getInputStream(entry)) {
                Files.copy(input, destination, StandardCopyOption.REPLACE_EXISTING);
            }
            DesktopFileSecurity.restrictToOwner(destination, false);
            if (!DesktopFileSecurity.isOwnerOnly(destination, false)) {
                throw new IOException("Native cache file is not owner-private: " + destination);
            }
        }
    }

    private static boolean cacheMatches(
            Path nativeDirectory,
            String artifactIdentity,
            String resourcePrefix,
            List<JarEntry> nativeEntries,
            JarFile jar) throws IOException {
        if (!DesktopFileSecurity.isOwnerOnly(nativeDirectory, true)) {
            return false;
        }
        Path marker = nativeDirectory.resolve(".complete");
        if (Files.isSymbolicLink(marker)
            || !Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)
            || !DesktopFileSecurity.isOwnerOnly(marker, false)
            || !artifactIdentity.equals(Files.readString(marker, StandardCharsets.UTF_8).trim())) {
            return false;
        }
        for (JarEntry entry : nativeEntries) {
            Path cachedFile = nativeDirectory.resolve(
                entry.getName().substring(resourcePrefix.length())).normalize();
            if (!cachedFile.startsWith(nativeDirectory)
                || Files.isSymbolicLink(cachedFile)
                || !Files.isRegularFile(cachedFile, LinkOption.NOFOLLOW_LINKS)
                || !DesktopFileSecurity.isOwnerOnly(cachedFile, false)
                || !sameDigest(entry, cachedFile, jar)) {
                return false;
            }
        }
        return true;
    }

    private static boolean sameDigest(JarEntry entry, Path cachedFile, JarFile jar)
            throws IOException {
        FULL_DIGEST_OPERATIONS.incrementAndGet();
        if (entry.getSize() >= 0 && Files.size(cachedFile) != entry.getSize()) {
            return false;
        }
        MessageDigest fromJar = digest();
        MessageDigest fromCache = digest();
        try (InputStream input = jar.getInputStream(entry)) {
            input.transferTo(newDigestOutput(fromJar));
        }
        try (InputStream input = Files.newInputStream(cachedFile)) {
            input.transferTo(newDigestOutput(fromCache));
        }
        return MessageDigest.isEqual(fromJar.digest(), fromCache.digest());
    }

    private static java.io.OutputStream newDigestOutput(MessageDigest digest) {
        return new java.io.OutputStream() {
            @Override
            public void write(int value) {
                digest.update((byte) value);
            }

            @Override
            public void write(byte[] bytes, int offset, int length) {
                digest.update(bytes, offset, length);
            }
        };
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable.", exception);
        }
    }

    private static String sha256(Path path) throws IOException {
        FULL_DIGEST_OPERATIONS.incrementAndGet();
        try (InputStream input = Files.newInputStream(path)) {
            MessageDigest digest = digest();
            input.transferTo(newDigestOutput(digest));
            return HexFormat.of().formatHex(digest.digest());
        }
    }

    private static String sha256(byte[] bytes) {
        MessageDigest digest = digest();
        return HexFormat.of().formatHex(digest.digest(bytes));
    }

    private static void moveDirectory(Path source, Path destination) throws IOException {
        rejectSymbolicLink(destination);
        try {
            Files.move(source, destination, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(source, destination);
        }
    }

    private static void rejectSymbolicLink(Path path) throws IOException {
        if (Files.isSymbolicLink(path)) {
            throw new IOException("Symbolic links are not allowed in native cache: " + path);
        }
    }

    private static void rejectSymbolicLinkAncestors(Path path) throws IOException {
        Path target = path.toAbsolutePath().normalize();
        Path current = target.getRoot();
        if (current == null) {
            current = Path.of("").toAbsolutePath().getRoot();
        }
        for (Path part : target) {
            current = current.resolve(part);
            rejectSymbolicLink(current);
        }
    }

    /**
     * Keep the native cache small after a successful extraction.  This is
     * deliberately best effort: an older JVM may still have a DLL loaded, or
     * another JVM may be extracting the same artifact.  Such entries are kept
     * when their per-artifact lock cannot be acquired, and deletion failures
     * are harmless on the next launch.
     */
    private static void pruneCacheBestEffort(Path currentNativeDirectory) {
        try {
            Path current = currentNativeDirectory.toAbsolutePath().normalize();
            Path cacheRoot = cacheRoot().toAbsolutePath().normalize();
            Path scopedRoot = current.getParent() == null ? null : current.getParent().getParent();
            if (scopedRoot == null
                || !scopedRoot.startsWith(cacheRoot)
                || !scopedRoot.getParent().equals(cacheRoot)
                || !secureExistingDirectory(scopedRoot)) {
                return;
            }
            Path currentArtifact = current.getParent();
            if (currentArtifact == null
                || !currentArtifact.getParent().equals(scopedRoot)
                || !currentArtifact.getFileName().toString().matches("[0-9a-f]{64}")) {
                return;
            }

            List<Path> artifacts;
            try (var entries = Files.list(scopedRoot)) {
                artifacts = entries
                    .filter(path -> !path.getFileName().toString().equals(VERIFIED_INDEX_DIRECTORY))
                    .filter(path -> path.getFileName().toString().matches("[0-9a-f]{64}"))
                    .filter(path -> {
                        try {
                            return secureExistingDirectory(path);
                        } catch (IOException ignored) {
                            return false;
                        }
                    })
                    .sorted(Comparator.comparingLong(NativeLibraryCache::lastModifiedMillis).reversed())
                    .toList();
            }

            int retained = 0;
            for (Path artifact : artifacts) {
                if (artifact.equals(currentArtifact) || retained < MAX_RETAINED_ARTIFACTS) {
                    retained++;
                    continue;
                }
                deleteArtifactIfUnlocked(scopedRoot, artifact);
            }
        } catch (IOException | RuntimeException ignored) {
            // Native extraction must remain usable even on restricted filesystems.
        }
    }

    static void pruneCacheForTests(Path currentNativeDirectory) {
        pruneCacheBestEffort(currentNativeDirectory);
    }

    private static long lastModifiedMillis(Path path) {
        try {
            return Files.getLastModifiedTime(path, LinkOption.NOFOLLOW_LINKS).toMillis();
        } catch (IOException ignored) {
            return Long.MIN_VALUE;
        }
    }

    private static void deleteArtifactIfUnlocked(Path scopedRoot, Path artifact) {
        if (!artifact.toAbsolutePath().normalize().getParent().equals(scopedRoot)
            || Files.isSymbolicLink(artifact)) {
            return;
        }
        if (hasUncertainUsageMarker(artifact)) {
            return;
        }
        List<FileChannel> channels = new java.util.ArrayList<>();
        List<FileLock> locks = new java.util.ArrayList<>();
        try {
            try (var entries = Files.list(artifact)) {
                for (Path candidate : entries
                    .filter(path -> path.getFileName().toString().endsWith(".lock"))
                    .toList()) {
                    rejectSymbolicLink(candidate);
                    FileChannel channel = FileChannel.open(
                        candidate, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                    channels.add(channel);
                    FileLock lock;
                    try {
                        lock = channel.tryLock();
                    } catch (OverlappingFileLockException | IOException unavailable) {
                        return;
                    }
                    if (lock == null) {
                        return;
                    }
                    locks.add(lock);
                }
            }
            deleteTreeBestEffort(artifact);
        } catch (IOException | RuntimeException ignored) {
            // Best effort only; the next successful launch will retry.
        } finally {
            for (FileLock lock : locks) {
                try {
                    lock.release();
                } catch (IOException ignored) {
                    // no-op
                }
            }
            for (FileChannel channel : channels) {
                try {
                    channel.close();
                } catch (IOException ignored) {
                    // no-op
                }
            }
        }
    }

    private static boolean hasUncertainUsageMarker(Path artifact) {
        try (var entries = Files.list(artifact)) {
            return entries.anyMatch(path -> {
                String name = path.getFileName().toString();
                return name.startsWith(".in-use-uncertain-")
                    && name.endsWith(".hold")
                    && !Files.isSymbolicLink(path);
            });
        } catch (IOException | RuntimeException ignored) {
            return true;
        }
    }

    private static void deleteTreeBestEffort(Path directory) {
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (var paths = Files.walk(directory)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // The cache is best effort; a running JVM may hold a native open.
                }
            });
        } catch (IOException ignored) {
            // Best effort cleanup only.
        }
    }
}
