package de.augmentia.qoc.runtime.spring;

import de.augmentia.oc.engine.core.contract.provider.FailureKind;
import de.augmentia.oc.engine.core.contract.provider.InvalidRequestClassification;
import de.augmentia.oc.engine.core.contract.provider.ModelEvent;
import de.augmentia.oc.engine.core.model.Option;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.retry.TransientAiException;

/**
 * Best-effort classification of Spring AI provider exceptions into the QOC
 * {@link FailureKind}. The QOC runtime decides retries from the kind, so 429
 * must be retryable and 401 must not.
 *
 * <p>Spring AI's generic exceptions carry no typed HTTP status. Until the
 * provider modules expose one, the status is read from the message when
 * present; a transient exception without a status counts as retryable.</p>
 */
public final class SpringFailureClassifier {

    private SpringFailureClassifier() {
    }

    public static ModelEvent.ProviderFailed classify(RuntimeException error) {
        return new ModelEvent.ProviderFailed(kind(error), message(error), Option.none(), Option.none());
    }

    public static FailureKind kind(RuntimeException error) {
        if (error == null) {
            return new FailureKind.ProviderInternal(Option.none());
        }
        String message = message(error);
        Integer status = status(message);
        if (status != null) {
            return switch (status) {
                case 401, 403 -> new FailureKind.Authentication(Option.none());
                case 402 -> new FailureKind.QuotaExceeded(Option.none());
                case 408 -> new FailureKind.Timeout();
                case 413 -> new FailureKind.InvalidRequest(InvalidRequestClassification.CONTEXT_OVERFLOW);
                case 429 -> new FailureKind.RateLimited(Option.none());
                default -> status >= 500
                        ? new FailureKind.ProviderInternal(Option.none())
                        : new FailureKind.InvalidRequest(InvalidRequestClassification.OTHER);
            };
        }
        if (isContextOverflow(message)) {
            return new FailureKind.InvalidRequest(InvalidRequestClassification.CONTEXT_OVERFLOW);
        }
        if (error instanceof TransientAiException) {
            return new FailureKind.RateLimited(Option.none());
        }
        if (error instanceof NonTransientAiException) {
            return new FailureKind.InvalidRequest(InvalidRequestClassification.OTHER);
        }
        return new FailureKind.ProviderInternal(Option.none());
    }

    private static boolean isContextOverflow(String message) {
        if (message == null) return false;
        String lower = message.toLowerCase(java.util.Locale.ROOT);
        return lower.contains("context_length_exceeded") || lower.contains("context window")
                || lower.contains("maximum context") || lower.contains("request too large");
    }

    private static Integer status(String message) {
        if (message == null) return null;
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("\\b(4\\d\\d|5\\d\\d)\\b").matcher(message);
        return matcher.find() ? Integer.valueOf(matcher.group(1)) : null;
    }

    private static String message(RuntimeException error) {
        return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
    }
}
