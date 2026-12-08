package de.augmentia.oc.engine.core.port.store;

import de.augmentia.oc.engine.core.model.EventDraft;
import de.augmentia.oc.engine.core.model.Seq;

import java.util.List;

/**
 * Optional journal capability: append events and write the conversation
 * projection in one backend transaction. Journals without this capability
 * keep the best-effort two-step path; the projection monitor then detects and
 * repairs drift.
 */
public interface AtomicProjectionJournal {

    Seq appendAllWithProjection(List<EventDraft> drafts, ProjectionWrite projection);
}
