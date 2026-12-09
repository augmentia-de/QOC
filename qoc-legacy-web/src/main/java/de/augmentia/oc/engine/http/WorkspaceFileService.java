package de.augmentia.oc.engine.http;

import de.augmentia.oc.engine.core.port.world.FileSystem;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Workspace-scoped file API used by the HTTP skin.
 *
 * <p>All paths are resolved against the current workspace and the user's
 * allowed base. The service owns the boundary checks; callers only translate
 * HTTP requests.</p>
 */
public final class WorkspaceFileService {

    public static final long MAX_READ_BYTES = 10L * 1024L * 1024L;
    public static final long MAX_ZIP_BYTES = 64L * 1024L * 1024L;

    private final Path workspaceBase;
    private final Supplier<Path> workspaceRoot;
    private final FileSystem fileSystem;

    public WorkspaceFileService(Path workspaceBase, Supplier<Path> workspaceRoot, FileSystem fileSystem) {
        if (workspaceBase == null || workspaceRoot == null || fileSystem == null) {
            throw new IllegalArgumentException("workspaceBase, workspaceRoot and fileSystem must not be null");
        }
        this.workspaceBase = workspaceBase.toAbsolutePath().normalize();
        this.workspaceRoot = workspaceRoot;
        this.fileSystem = fileSystem;
    }

    public Path allowedBaseFor(String user, boolean isAdmin) {
        Path root = workspaceRoot.get();
        Path allowedBase = root;
        if (user != null && !user.isBlank() && !"opencode".equalsIgnoreCase(user)
                && !"anonymous".equalsIgnoreCase(user) && !"local".equalsIgnoreCase(user)) {
            if (!isAdmin) {
                Path userBase = workspaceBase.resolve("user-ws").resolve(user).normalize();
                if (userBase.startsWith(workspaceBase)) {
                    allowedBase = userBase;
                }
            } else {
                allowedBase = workspaceBase;
            }
        }
        return allowedBase;
    }

    public List<FileEntry> listFiles(String path) {
        return listFiles(path, null, false);
    }

    public List<FileEntry> listFiles(String path, String user, boolean isAdmin) {
        String target = (path == null || path.isBlank()) ? "." : path;
        Path root = workspaceRoot.get();
        Path allowedBase = allowedBaseFor(user, isAdmin);
        if (!root.startsWith(allowedBase) && !root.equals(allowedBase)) {
            root = allowedBase;
        }
        Path resolved = root.resolve(target).normalize();
        if (!resolved.startsWith(root) || !resolved.startsWith(allowedBase)) {
            throw new IllegalArgumentException("path escapes workspace: " + path);
        }
        resolved = fileSystem.realPath(resolved);
        ensureWithin(resolved, root, allowedBase);
        List<FileEntry> entries = new ArrayList<>();
        for (Path child : fileSystem.list(resolved)) {
            try {
                Path realChild = fileSystem.realPath(child);
                ensureWithin(realChild, root, allowedBase);
                FileSystem.FileStat stat = fileSystem.stat(realChild);
                entries.add(new FileEntry(realChild.getFileName().toString(), realChild.toString(),
                        root.relativize(realChild).toString().replace('\\', '/'),
                        stat.directory(), stat.size()));
            } catch (RuntimeException ignored) {
                // A disappearing or escaping entry must not fail the whole listing.
            }
        }
        return entries;
    }

    public String readFile(String path) {
        return readFile(path, null, false);
    }

    public String readFile(String path, String user, boolean isAdmin) {
        Path resolved = resolveRead(path, user, isAdmin);
        if (Files.isDirectory(resolved)) {
            throw new IllegalArgumentException("path is a directory: " + path);
        }
        ensureReadableSize(resolved, path);
        return fileSystem.readText(resolved);
    }

    public byte[] readFileBytes(String path) {
        return readFileBytes(path, null, false);
    }

    public byte[] readFileBytes(String path, String user, boolean isAdmin) {
        Path resolved = resolveRead(path, user, isAdmin);
        if (Files.isDirectory(resolved)) {
            throw new IllegalArgumentException("path is a directory: " + path);
        }
        ensureReadableSize(resolved, path);
        return fileSystem.read(resolved);
    }

    public void writeFile(String path, byte[] content) {
        writeFile(path, content, null, false);
    }

    public void writeFile(String path, byte[] content, String user, boolean isAdmin) {
        Path resolved = resolveWrite(path, user, isAdmin);
        fileSystem.write(resolved, content == null ? new byte[0] : content);
    }

    public void createFile(String path, String content) {
        createFile(path, content, null, false);
    }

    public void createFile(String path, String content, String user, boolean isAdmin) {
        writeFile(path, (content == null ? "" : content).getBytes(java.nio.charset.StandardCharsets.UTF_8),
                user, isAdmin);
    }

    public void deletePath(String path) {
        deletePath(path, null, false);
    }

    public void deletePath(String path, String user, boolean isAdmin) {
        Path root = workspaceRoot.get();
        Path allowedBase = allowedBaseFor(user, isAdmin);
        if (!root.startsWith(allowedBase) && !root.equals(allowedBase)) {
            root = allowedBase;
        }
        Path resolved = root.resolve(path == null ? "" : path).normalize();
        if (!resolved.startsWith(root) || !resolved.startsWith(allowedBase)) {
            throw new IllegalArgumentException("path escapes workspace: " + path);
        }
        if (resolved.equals(allowedBase) || resolved.equals(root)) {
            throw new IllegalArgumentException("cannot delete the workspace root");
        }
        if (!Files.exists(resolved)) {
            throw new IllegalArgumentException("path does not exist: " + path);
        }
        try {
            Files.walkFileTree(resolved, new java.nio.file.SimpleFileVisitor<>() {
                @Override
                public java.nio.file.FileVisitResult visitFile(Path file,
                        java.nio.file.attribute.BasicFileAttributes attrs) throws IOException {
                    Files.delete(file);
                    return java.nio.file.FileVisitResult.CONTINUE;
                }

                @Override
                public java.nio.file.FileVisitResult postVisitDirectory(Path dir,
                        IOException exc) throws IOException {
                    if (exc != null) throw exc;
                    Files.delete(dir);
                    return java.nio.file.FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new java.io.UncheckedIOException("cannot delete: " + path, e);
        }
    }

    public byte[] zipDirectory(String path) {
        return zipDirectory(path, null, false);
    }

    public byte[] zipDirectory(String path, String user, boolean isAdmin) {
        Path root = workspaceRoot.get();
        Path allowedBase = allowedBaseFor(user, isAdmin);
        if (!root.startsWith(allowedBase) && !root.equals(allowedBase)) root = allowedBase;
        Path dir = fileSystem.realPath(resolvePath(path));
        ensureWithin(dir, root, allowedBase);
        if (!Files.isDirectory(dir)) {
            throw new IllegalArgumentException("path is not a directory: " + path);
        }
        String prefix = dir.getFileName() == null ? "download" : dir.getFileName().toString();
        try (java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
             java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(out)) {
            try (java.util.stream.Stream<Path> walk = Files.walk(dir)) {
                for (Path entry : walk.sorted().toList()) {
                    if (entry.equals(dir)) continue;
                    String name = prefix + "/" + dir.relativize(entry).toString().replace('\\', '/');
                    if (Files.isDirectory(entry)) {
                        zip.putNextEntry(new java.util.zip.ZipEntry(name + "/"));
                        zip.closeEntry();
                    } else {
                        zip.putNextEntry(new java.util.zip.ZipEntry(name));
                        Files.copy(entry, zip);
                        zip.closeEntry();
                    }
                    if (out.size() > MAX_ZIP_BYTES) {
                        throw new IllegalArgumentException("directory exceeds maximum zip size of "
                                + MAX_ZIP_BYTES + " bytes");
                    }
                }
            }
            zip.finish();
            return out.toByteArray();
        } catch (IOException e) {
            throw new java.io.UncheckedIOException("cannot zip: " + path, e);
        }
    }

    private Path resolveRead(String path, String user, boolean isAdmin) {
        Path root = workspaceRoot.get();
        Path allowedBase = allowedBaseFor(user, isAdmin);
        if (!root.startsWith(allowedBase) && !root.equals(allowedBase)) {
            root = allowedBase;
        }
        Path resolved = root.resolve(path == null ? "" : path).normalize();
        if (!resolved.startsWith(root) || !resolved.startsWith(allowedBase)) {
            throw new IllegalArgumentException("path escapes workspace: " + path);
        }
        Path real = fileSystem.realPath(resolved);
        ensureWithin(real, root, allowedBase);
        return real;
    }

    private Path resolveWrite(String path, String user, boolean isAdmin) {
        Path root = workspaceRoot.get();
        Path allowedBase = allowedBaseFor(user, isAdmin);
        if (!root.startsWith(allowedBase) && !root.equals(allowedBase)) {
            root = allowedBase;
        }
        Path resolved = root.resolve(path == null ? "" : path).normalize();
        if (!resolved.startsWith(root) || !resolved.startsWith(allowedBase)) {
            throw new IllegalArgumentException("path escapes workspace: " + path);
        }
        Path existing = resolved;
        while (existing != null && !Files.exists(existing)) {
            existing = existing.getParent();
        }
        if (existing == null) {
            throw new IllegalArgumentException("path escapes workspace: " + path);
        }
        Path realExisting = fileSystem.realPath(existing);
        ensureWithin(realExisting, root, allowedBase);
        Path target = realExisting.resolve(existing.relativize(resolved)).normalize();
        ensureWithin(target, root, allowedBase);
        return target;
    }

    private void ensureReadableSize(Path path, String requested) {
        try {
            long size = fileSystem.stat(path).size();
            if (size > MAX_READ_BYTES) {
                throw new IllegalArgumentException("file exceeds maximum read size of "
                        + MAX_READ_BYTES + " bytes: " + requested);
            }
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("cannot read file: " + requested, e);
        }
    }

    private static void ensureWithin(Path path, Path root, Path allowedBase) {
        if (path == null || root == null || allowedBase == null
                || !path.startsWith(root) || !path.startsWith(allowedBase)) {
            throw new IllegalArgumentException("path escapes workspace: " + path);
        }
    }

    private Path resolvePath(String path) {
        if (path == null || path.isBlank()) throw new IllegalArgumentException("path must not be blank");
        Path root = workspaceRoot.get();
        Path resolved = root.resolve(path).normalize();
        if (!resolved.startsWith(root)) {
            throw new IllegalArgumentException("path escapes workspace: " + path);
        }
        return resolved;
    }

    public record FileEntry(String name, String path, String relative, boolean directory, long size) {
    }
}
