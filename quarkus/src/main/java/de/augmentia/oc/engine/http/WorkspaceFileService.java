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
                && !"anonymous".equalsIgnoreCase(user) && !"local".equalsIgnoreCase(user)
                && !"admin".equalsIgnoreCase(user)) {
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
        List<FileEntry> entries = new ArrayList<>();
        for (Path child : fileSystem.list(resolved)) {
            try {
                FileSystem.FileStat stat = fileSystem.stat(child);
                entries.add(new FileEntry(child.getFileName().toString(), child.toString(),
                        root.relativize(child).toString().replace('\\', '/'),
                        stat.directory(), stat.size()));
            } catch (RuntimeException ignored) {
                // A disappearing entry must not fail the whole listing.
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
        Path dir = fileSystem.realPath(resolvePath(path));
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
        return fileSystem.realPath(resolved);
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
        return resolved;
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
