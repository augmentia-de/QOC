package de.augmentia.qoc.team.adapter;

import de.augmentia.qoc.team.domain.TeamPack;
import de.augmentia.qoc.team.store.TeamPackSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Reads packs from a directory {@code <root>/<id>.json} or {@code <root>/<id>/manifest.json}. */
final class FileTeamPackSource implements TeamPackSource {

    private final Path root;

    FileTeamPackSource(Path root) {
        if (root == null) throw new IllegalArgumentException("root must not be null");
        this.root = root.toAbsolutePath().normalize();
    }

    @Override
    public Optional<TeamPack> find(String id) {
        Optional<Path> file = resolve(id);
        if (file.isEmpty()) return Optional.empty();
        try {
            return Optional.of(PackJson.parse(Files.readAllBytes(file.get()), id.trim()));
        } catch (IOException e) {
            throw new IllegalStateException("cannot read pack " + file.get(), e);
        }
    }

    @Override
    public List<String> ids() {
        if (!Files.isDirectory(root)) return List.of();
        List<String> ids = new ArrayList<>();
        try (var stream = Files.list(root)) {
            stream.forEach(path -> {
                String name = path.getFileName().toString();
                if (name.endsWith(".json")) ids.add(name.substring(0, name.length() - 5));
                else if (Files.isDirectory(path) && Files.isRegularFile(path.resolve("manifest.json"))) {
                    ids.add(name);
                }
            });
        } catch (IOException e) {
            throw new IllegalStateException("cannot list packs in " + root, e);
        }
        return List.copyOf(ids);
    }

    private Optional<Path> resolve(String id) {
        if (id == null || id.isBlank()) return Optional.empty();
        String safe = id.trim().replaceAll("[^A-Za-z0-9._-]", "");
        if (!safe.equals(id.trim()) || safe.startsWith(".")) return Optional.empty();
        for (Path candidate : List.of(root.resolve(safe + ".json"), root.resolve(safe).resolve("manifest.json"))) {
            Path normalized = candidate.normalize();
            if (normalized.startsWith(root) && Files.isRegularFile(normalized)) {
                return Optional.of(normalized);
            }
        }
        return Optional.empty();
    }
}
