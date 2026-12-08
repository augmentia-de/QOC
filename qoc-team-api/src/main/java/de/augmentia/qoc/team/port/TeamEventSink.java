package de.augmentia.qoc.team.port;

import java.util.Map;

/** Host port for team audit events. Implementations must never drop silently. */
public interface TeamEventSink {

    void emit(String type, Map<String, Object> data);
}
