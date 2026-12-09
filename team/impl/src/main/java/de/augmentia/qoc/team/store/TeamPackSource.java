package de.augmentia.qoc.team.store;

import de.augmentia.qoc.team.domain.TeamPack;

import java.util.List;
import java.util.Optional;

/**
 * Source of team packs (classpath or file system).
 *
 * <p>Readers only return data. Validation happens in
 * {@link de.augmentia.qoc.team.app.TeamPackValidator}, so every source is
 * subject to the same rules.</p>
 */
public interface TeamPackSource {

    Optional<TeamPack> find(String id);

    List<String> ids();
}
