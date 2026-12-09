package de.augmentia.oc.engine.adapter.langchain4j.provider;

import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.request.ChatRequestParameters;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/** Test double: records requests and replays a scripted handler interaction. */
final class ScriptedStreamingChatModel implements StreamingChatModel {

    private final Consumer<StreamingChatResponseHandler> script;
    private final ChatRequestParameters defaults;
    final List<ChatRequest> requests = Collections.synchronizedList(new ArrayList<>());

    ScriptedStreamingChatModel(Consumer<StreamingChatResponseHandler> script) {
        this(script, null);
    }

    ScriptedStreamingChatModel(Consumer<StreamingChatResponseHandler> script, ChatRequestParameters defaults) {
        this.script = script;
        this.defaults = defaults;
    }

    @Override
    public void chat(ChatRequest request, StreamingChatResponseHandler handler) {
        requests.add(request);
        script.accept(handler);
    }

    @Override
    public ChatRequestParameters defaultRequestParameters() {
        return defaults;
    }

    ChatRequest lastRequest() {
        synchronized (requests) {
            return requests.getLast();
        }
    }
}
