package de.augmentia.oc.engine.runtime.session.delivery;

import de.augmentia.oc.engine.core.model.EventDraft;
import de.augmentia.oc.engine.core.model.InboxEntry;
import de.augmentia.oc.engine.core.model.InboxId;
import de.augmentia.oc.engine.core.model.InboxItem;
import de.augmentia.oc.engine.core.model.Message;
import de.augmentia.oc.engine.core.model.MessageId;
import de.augmentia.oc.engine.core.model.SessionEvent;
import de.augmentia.oc.engine.core.model.SessionId;
import de.augmentia.oc.engine.core.port.runtime.Clock;
import de.augmentia.oc.engine.core.port.store.AtomicProjectionJournal;
import de.augmentia.oc.engine.core.port.store.ConversationStore;
import de.augmentia.oc.engine.core.port.store.Journal;
import de.augmentia.oc.engine.core.port.store.SessionReader;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * Delivery as a transaction: parked queue inputs are released one at a time;
 * steer inputs are released immediately. Per-session serialization keeps
 * admission, delivery and cancellation from overtaking each other.
 */
public final class Delivery {

    private final Journal journal;
    private final SessionReader sessions;
    private final ConversationStore conversation;
    private final Clock clock;
    private final BiConsumer<SessionId, InboxId> removeInbox;
    private final Map<SessionId, Object> locks = new ConcurrentHashMap<>();

    public Delivery(Journal journal, SessionReader sessions,
                    BiConsumer<SessionId, InboxId> removeInbox) {
        this(journal, sessions, null, null, removeInbox);
    }

    public Delivery(Journal journal, SessionReader sessions, ConversationStore conversation,
                    Clock clock, BiConsumer<SessionId, InboxId> removeInbox) {
        if (journal == null || sessions == null || removeInbox == null) {
            throw new IllegalArgumentException("delivery dependencies must not be null");
        }
        this.journal = journal;
        this.sessions = sessions;
        this.conversation = conversation;
        this.clock = clock;
        this.removeInbox = removeInbox;
    }

    public int deliver(SessionId session) {
        if (session == null) throw new IllegalArgumentException("session must not be null");
        Object lock = locks.computeIfAbsent(session, key -> new Object());
        synchronized (lock) {
            List<InboxEntry> inbox = sessions.inbox(session);
            List<InboxEntry> steer = inbox.stream()
                    .filter(entry -> entry.delivery() == de.augmentia.oc.engine.core.model.Delivery.STEER)
                    .toList();
            if (!steer.isEmpty()) {
                return deliverAll(session, steer);
            }

            List<InboxEntry> queue = new ArrayList<>(inbox.stream()
                    .filter(entry -> entry.delivery() == de.augmentia.oc.engine.core.model.Delivery.QUEUE)
                    .toList());
            queue.sort(Comparator.comparing(entry -> entry.enqueuedSeq().value()));
            if (queue.isEmpty()) return 0;
            return deliverAll(session, List.of(queue.getFirst()));
        }
    }

    private int deliverAll(SessionId session, List<InboxEntry> entries) {
        int delivered = 0;
        for (InboxEntry entry : entries) {
            EventDraft draft = new EventDraft(session.value(), 1,
                    new SessionEvent.InboxDelivered(session, entry.id()));
            Message message = (conversation != null && clock != null)
                    ? messageOf(entry.item()) : null;
            if (message != null) {
                if (journal instanceof AtomicProjectionJournal atomic) {
                    atomic.appendAllWithProjection(List.of(draft),
                            transaction -> transaction.insert(session, message));
                } else {
                    journal.append(draft);
                    conversation.insert(session, conversation.nextSeq(session), message);
                }
            } else {
                journal.append(draft);
            }
            removeInbox.accept(session, entry.id());
            delivered++;
        }
        return delivered;
    }

    private Message messageOf(InboxItem item) {
        if (item instanceof InboxItem.UserItem user) {
            return new Message.UserMessage(MessageId.create(), user.text(), user.files(),
                    user.agents(), user.skills(), user.metadata(), clock.now());
        }
        if (item instanceof InboxItem.SyntheticItem synthetic) {
            return new Message.SyntheticMessage(MessageId.create(), synthetic.text(),
                    synthetic.description(), synthetic.metadata(), clock.now());
        }
        return null;
    }
}
