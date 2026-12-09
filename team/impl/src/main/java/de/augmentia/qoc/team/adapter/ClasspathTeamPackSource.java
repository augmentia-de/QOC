package de.augmentia.qoc.team.adapter;

import de.augmentia.qoc.team.domain.TeamPack;
import de.augmentia.qoc.team.store.TeamPackSource;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Reads packs from {@code team-packs/<id>.json} or {@code team-packs/<id>/manifest.json}. */
final class ClasspathTeamPackSource implements TeamPackSource {

    private static final String ROOT = "team-packs/";

    private final ClassLoader loader;

    ClasspathTeamPackSource(ClassLoader loader) {
        this.loader = loader == null ? ClasspathTeamPackSource.class.getClassLoader() : loader;
    }

    @Override
    public Optional<TeamPack> find(String id) {
        if (id == null || id.isBlank()) return Optional.empty();
        String safe = id.trim().replaceAll("[^A-Za-z0-9._-]", "");
        if (!safe.equals(id.trim())) return Optional.empty();
        for (String resource : List.of(ROOT + safe + ".json", ROOT + safe + "/manifest.json")) {
            try (InputStream in = loader.getResourceAsStream(resource)) {
                if (in != null) return Optional.of(PackJson.parse(in.readAllBytes(), safe));
            } catch (IOException e) {
                throw new IllegalStateException("cannot read pack " + resource, e);
            }
        }
        return Optional.empty();
    }

    @Override
    public List<String> ids() {
        // Classpath directory listing is not portable (native image); the
        // manifest id is authoritative and lookups are by id.
        return List.of();
    }
}
