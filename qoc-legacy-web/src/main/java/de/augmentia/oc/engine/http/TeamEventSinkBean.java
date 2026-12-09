package de.augmentia.oc.engine.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import de.augmentia.qoc.team.port.TeamEventSink;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.jboss.logging.Logger;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Audit sink for team events. Every event is logged and published on the live
 * feed; there is deliberately no silent no-op implementation.
 */
@ApplicationScoped
public class TeamEventSinkBean implements TeamEventSink {

    private static final Logger LOG = Logger.getLogger(TeamEventSinkBean.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    @Inject
    EventBus eventBus;

    @Override
    public void emit(String type, Map<String, Object> data) {
        String eventType = type == null || type.isBlank() ? "team.event" : type;
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", eventType);
        payload.put("data", data == null ? Map.of() : data);
        try {
            String json = JSON.writeValueAsString(payload);
            if (eventBus != null) eventBus.publishLive("team", json);
            LOG.infof("team event %s", json);
        } catch (RuntimeException e) {
            LOG.warnf("team event %s could not be serialized: %s", eventType, e.getMessage());
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            LOG.warnf("team event %s could not be serialized: %s", eventType, e.getMessage());
        }
    }
}
