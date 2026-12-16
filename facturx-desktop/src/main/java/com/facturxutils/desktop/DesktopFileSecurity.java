package com.facturxutils.desktop;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.FileAttributeView;
import java.nio.file.attribute.GroupPrincipal;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.UserPrincipal;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Small platform-neutral boundary for files that contain executable or secret
 * desktop state.  The implementation uses the strongest standard JDK file
 * security view available on the host; it never follows a symbolic link.
 */
public final class DesktopFileSecurity {
    private static final Set<PosixFilePermission> OWNER_DIRECTORY_PERMISSIONS = Set.of(
        PosixFilePermission.OWNER_READ,
        PosixFilePermission.OWNER_WRITE,
        PosixFilePermission.OWNER_EXECUTE);
    private static final Set<PosixFilePermission> OWNER_FILE_PERMISSIONS = Set.of(
        PosixFilePermission.OWNER_READ,
        PosixFilePermission.OWNER_WRITE);

    private DesktopFileSecurity() {
    }

    /**
     * Restrict an existing file or directory to its owner.  The return value is
     * false only when the underlying filesystem exposes neither POSIX modes nor
     * Windows ACLs; callers can then choose an appropriate platform fallback.
     */
    public static boolean restrictToOwner(Path path, boolean directory) throws IOException {
        Path target = checkedPath(path);
        if (directory != Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)
            || (!directory && !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS))) {
            throw new IOException("Expected " + (directory ? "directory" : "file")
                + " for private desktop state: " + target);
        }

        AclFileAttributeView acl = Files.getFileAttributeView(
            target, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (acl != null) {
            claimFromGroupOwner(target, acl);
            ensureOwner(target, acl.getOwner());
            acl.setAcl(List.of(ownerAcl(acl.getOwner(), directory)));
            if (!isOwnerOnlyAcl(target)) {
                throw new IOException("Could not restrict Windows ACLs for " + target);
            }
            return true;
        }

        FileAttributeView posix = Files.getFileAttributeView(
            target, java.nio.file.attribute.PosixFileAttributeView.class,
            LinkOption.NOFOLLOW_LINKS);
        if (posix != null) {
            ensureOwner(target, Files.getOwner(target, LinkOption.NOFOLLOW_LINKS));
            Files.setPosixFilePermissions(target,
                directory ? OWNER_DIRECTORY_PERMISSIONS : OWNER_FILE_PERMISSIONS);
            Set<PosixFilePermission> actual = Files.getPosixFilePermissions(
                target, LinkOption.NOFOLLOW_LINKS);
            Set<PosixFilePermission> expected = directory
                ? OWNER_DIRECTORY_PERMISSIONS : OWNER_FILE_PERMISSIONS;
            if (!actual.equals(expected)) {
                throw new IOException("Could not restrict POSIX permissions for " + target);
            }
            return true;
        }

        return false;
    }

    /** Return whether an existing path is owner-only and free of symlinks. */
    public static boolean isOwnerOnly(Path path, boolean directory) throws IOException {
        Path target = checkedPath(path);
        if (directory != Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)
            || (!directory && !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS))) {
            return false;
        }
        AclFileAttributeView acl = Files.getFileAttributeView(
            target, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (acl != null) {
            ensureOwner(target, acl.getOwner());
            return isOwnerOnlyAcl(target);
        }
        FileAttributeView posix = Files.getFileAttributeView(
            target, java.nio.file.attribute.PosixFileAttributeView.class,
            LinkOption.NOFOLLOW_LINKS);
        if (posix != null) {
            ensureOwner(target, Files.getOwner(target, LinkOption.NOFOLLOW_LINKS));
            Set<PosixFilePermission> expected = directory
                ? OWNER_DIRECTORY_PERMISSIONS : OWNER_FILE_PERMISSIONS;
            return Files.getPosixFilePermissions(target, LinkOption.NOFOLLOW_LINKS)
                .equals(expected);
        }
        return false;
    }

    private static Path checkedPath(Path path) throws IOException {
        if (path == null) {
            throw new IOException("Desktop security path must not be null.");
        }
        Path target = path.toAbsolutePath().normalize();
        if (Files.isSymbolicLink(target)) {
            throw new IOException("Symbolic links are not allowed for desktop state: " + target);
        }
        return target;
    }

    private static AclEntry ownerAcl(UserPrincipal owner, boolean directory) {
        EnumSet<AclEntryPermission> permissions = EnumSet.of(
            AclEntryPermission.READ_DATA,
            AclEntryPermission.WRITE_DATA,
            AclEntryPermission.APPEND_DATA,
            AclEntryPermission.READ_NAMED_ATTRS,
            AclEntryPermission.WRITE_NAMED_ATTRS,
            AclEntryPermission.READ_ATTRIBUTES,
            AclEntryPermission.WRITE_ATTRIBUTES,
            AclEntryPermission.DELETE,
            AclEntryPermission.READ_ACL,
            AclEntryPermission.WRITE_ACL,
            AclEntryPermission.SYNCHRONIZE);
        if (directory) {
            permissions.add(AclEntryPermission.LIST_DIRECTORY);
            permissions.add(AclEntryPermission.ADD_FILE);
            permissions.add(AclEntryPermission.ADD_SUBDIRECTORY);
            permissions.add(AclEntryPermission.DELETE_CHILD);
        } else {
            permissions.add(AclEntryPermission.EXECUTE);
        }
        EnumSet<AclEntryFlag> flags = EnumSet.noneOf(AclEntryFlag.class);
        return AclEntry.newBuilder()
            .setType(AclEntryType.ALLOW)
            .setPrincipal(owner)
            .setPermissions(permissions)
            .setFlags(flags)
            .build();
    }

    private static boolean isOwnerOnlyAcl(Path target) throws IOException {
        AclFileAttributeView acl = Files.getFileAttributeView(
            target, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (acl == null) {
            return false;
        }
        UserPrincipal owner = acl.getOwner();
        List<AclEntry> entries = acl.getAcl();
        if (entries.size() != 1) {
            return false;
        }
        AclEntry entry = entries.get(0);
        return entry.type() == AclEntryType.ALLOW
            && samePrincipal(owner, entry.principal())
            && entry.flags().isEmpty();
    }

    /**
     * An elevated administrator's new files belong to the Administrators group rather than to
     * the user (Run as administrator, or UAC turned off). Only an administrator or the system can
     * make a group the owner, so such state is taken over for the current user before its ACL is
     * narrowed; otherwise a later run without elevation could not open it.
     */
    private static void claimFromGroupOwner(Path target, AclFileAttributeView acl) throws IOException {
        UserPrincipal owner = acl.getOwner();
        if (owner instanceof GroupPrincipal) {
            UserPrincipal expected = expectedOwner(target);
            if (!samePrincipal(expected, owner)) {
                acl.setOwner(expected);
            }
        }
    }

    private static void ensureOwner(Path target, UserPrincipal actual) throws IOException {
        UserPrincipal expected = expectedOwner(target);
        if (!samePrincipal(expected, actual)) {
            throw new IOException("Desktop state is not owned by the current user: " + target);
        }
    }

    private static UserPrincipal expectedOwner(Path target) throws IOException {
        String user = System.getProperty("user.name", "").trim();
        if (!user.isEmpty()) {
            try {
                return FileSystems.getDefault().getUserPrincipalLookupService()
                    .lookupPrincipalByName(user);
            } catch (IOException | RuntimeException ignored) {
                // Fall back to the owner of the profile if the provider does not
                // expose name lookup (some sandboxed Unix filesystems).
            }
        }
        Path home = Path.of(System.getProperty("user.home", ""))
            .toAbsolutePath().normalize();
        if (Files.exists(home, LinkOption.NOFOLLOW_LINKS)) {
            return Files.getOwner(home, LinkOption.NOFOLLOW_LINKS);
        }
        throw new IOException("Current user cannot be determined for " + target);
    }

    private static boolean samePrincipal(UserPrincipal first, UserPrincipal second) {
        if (first == null || second == null) {
            return false;
        }
        return first.equals(second)
            || first.getName().equalsIgnoreCase(second.getName());
    }
}
