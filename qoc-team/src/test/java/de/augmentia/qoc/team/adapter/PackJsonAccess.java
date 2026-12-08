package de.augmentia.qoc.team.adapter;

import de.augmentia.qoc.team.domain.TeamPack;

import java.util.Map;

/** Test bridge to the package-private pack parser. */
public final class PackJsonAccess {

    private PackJsonAccess() {
    }

    public static TeamPack parse(Map<String, Object> raw) {
        return PackJson.parse(raw, String.valueOf(raw.getOrDefault("id", "pack")));
    }
}
