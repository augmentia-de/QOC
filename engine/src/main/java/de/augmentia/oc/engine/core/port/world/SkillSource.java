package de.augmentia.oc.engine.core.port.world;

import de.augmentia.oc.engine.core.model.Option;
import de.augmentia.oc.engine.core.model.SkillDescriptor;
import de.augmentia.oc.engine.core.model.SkillResourceRef;

import java.util.List;

/**
 * Optional source for skill definitions and their resources. QOC owns the
 * selection/visibility rules; a source only lists and loads.
 */
public interface SkillSource {

    List<SkillDescriptor> list();

    Option<SkillDescriptor> get(String name);

    default List<SkillResourceRef> resources(String name) {
        return List.of();
    }
}
