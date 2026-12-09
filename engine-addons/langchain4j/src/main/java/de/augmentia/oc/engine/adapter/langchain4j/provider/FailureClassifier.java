package de.augmentia.oc.engine.adapter.langchain4j.provider;

import de.augmentia.oc.engine.core.contract.provider.FailureKind;
import de.augmentia.oc.engine.core.contract.provider.InvalidRequestClassification;
import de.augmentia.oc.engine.core.contract.provider.TransportDelivery;
import de.augmentia.oc.engine.core.contract.provider.TransportOperation;
import de.augmentia.oc.engine.core.model.Option;

import dev.langchain4j.exception.AuthenticationException;
import dev.langchain4j.exception.ContentFilteredException;
import dev.langchain4j.exception.HttpException;
import dev.langchain4j.exception.InvalidRequestException;
import dev.langchain4j.exception.ModelNotFoundException;
import dev.langchain4j.exception.RateLimitException;
import dev.langchain4j.exception.TimeoutException;
import dev.langchain4j.exception.UnsupportedFeatureException;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.http.HttpTimeoutException;

/**
 * Closed mapping from LangChain4j/JDK exceptions to QOC {@link FailureKind}.
 *
 * <p>Only typed exceptions are inspected. The single message-based decision is
 * the context-overflow hint inside an {@link InvalidRequestException}, because
 * providers report overflow as a 400 with a free-text body; the patterns are
 * deliberately narrow so an ordinary invalid request never triggers
 * compaction.</p>
 */
final class FailureClassifier {

    private FailureClassifier() {
    }

    static FailureKind classify(Throwable error) {
        Throwable typed = firstTyped(error);
        if (typed == null) return new FailureKind.ProviderInternal(Option.none());
        if (typed instanceof AuthenticationException) {
            return new FailureKind.Authentication(Option.none());
        }
        if (typed instanceof RateLimitException) {
            return new FailureKind.RateLimited(Option.none());
        }
        if (typed instanceof TimeoutException) {
            return new FailureKind.Timeout();
        }
        if (typed instanceof ContentFilteredException) {
            return new FailureKind.ContentPolicy();
        }
        if (typed instanceof UnsupportedFeatureException unsupported) {
            return new FailureKind.UnsupportedOperation(unsupported.getMessage());
        }
        if (typed instanceof ModelNotFoundException) {
            return new FailureKind.InvalidRequest(InvalidRequestClassification.OTHER);
        }
        if (typed instanceof InvalidRequestException invalid) {
            return new FailureKind.InvalidRequest(classifyInvalidRequest(invalid.getMessage()));
        }
        if (typed instanceof HttpException http) {
            return classifyStatus(http.statusCode(), http.getMessage());
        }
        if (typed instanceof InterruptedIOException || typed instanceof HttpTimeoutException
                || typed instanceof java.util.concurrent.TimeoutException) {
            return new FailureKind.Timeout();
        }
        if (typed instanceof IOException) {
            return new FailureKind.Transport(TransportDelivery.UNSENT, TransportOperation.SEND,
                    typed.getClass().getSimpleName());
        }
        return new FailureKind.ProviderInternal(Option.none());
    }

    private static FailureKind classifyStatus(int status, String message) {
        if (status == 401 || status == 403) return new FailureKind.Authentication(Option.none());
        if (status == 429) return new FailureKind.RateLimited(Option.none());
        if (status == 408 || status == 504) return new FailureKind.Timeout();
        if (status == 400 || status == 404 || status == 413 || status == 422) {
            return new FailureKind.InvalidRequest(classifyInvalidRequest(message));
        }
        return new FailureKind.ProviderInternal(Option.none());
    }

    private static InvalidRequestClassification classifyInvalidRequest(String message) {
        String lower = message == null ? "" : message.toLowerCase(java.util.Locale.ROOT);
        boolean mentionsContext = lower.contains("context")
                || lower.contains("token limit")
                || lower.contains("too many tokens")
                || lower.contains("prompt is too long");
        boolean overflow = lower.contains("overflow")
                || lower.contains("too long")
                || lower.contains("too many tokens")
                || lower.contains("maximum")
                || lower.contains("exceed")
                || lower.contains("length");
        return mentionsContext && overflow
                ? InvalidRequestClassification.CONTEXT_OVERFLOW
                : InvalidRequestClassification.OTHER;
    }

    /**
     * Walks the cause chain and returns the first LangChain4j/JDK exception that
     * carries a typed meaning. LC providers wrap transport errors in
     * {@code RuntimeException}s, so the cause is usually the informative node.
     */
    private static Throwable firstTyped(Throwable error) {
        Throwable current = error;
        int depth = 0;
        while (current != null && depth++ < 16) {
            if (current instanceof dev.langchain4j.exception.LangChain4jException
                    || current instanceof IOException
                    || current instanceof java.util.concurrent.TimeoutException) {
                return current;
            }
            current = current.getCause();
        }
        return error;
    }
}
