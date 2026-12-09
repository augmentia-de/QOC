package de.augmentia.qoc.runtime.spring;

import de.augmentia.oc.engine.core.contract.provider.FailureKind;
import de.augmentia.oc.engine.core.contract.provider.InvalidRequestClassification;
import org.junit.jupiter.api.Test;
import org.springframework.ai.retry.TransientAiException;

import static org.assertj.core.api.Assertions.assertThat;

class SpringFailureClassifierTest {

    @Test
    void rateLimitIsRetryable() {
        assertThat(SpringFailureClassifier.kind(new RuntimeException("HTTP 429 Too Many Requests")))
                .isInstanceOf(FailureKind.RateLimited.class);
    }

    @Test
    void authenticationIsNotRetryable() {
        assertThat(SpringFailureClassifier.kind(new RuntimeException("401 Unauthorized")))
                .isInstanceOf(FailureKind.Authentication.class);
    }

    @Test
    void contextOverflowIsInvalidRequest() {
        FailureKind kind = SpringFailureClassifier.kind(
                new RuntimeException("context_length_exceeded: the request is too long"));
        assertThat(kind).isInstanceOf(FailureKind.InvalidRequest.class);
        assertThat(((FailureKind.InvalidRequest) kind).classification())
                .isEqualTo(InvalidRequestClassification.CONTEXT_OVERFLOW);
    }

    @Test
    void transientWithoutStatusIsRetryable() {
        assertThat(SpringFailureClassifier.kind(new TransientAiException("connection reset")))
                .isInstanceOf(FailureKind.RateLimited.class);
    }

    @Test
    void serverErrorIsProviderInternal() {
        assertThat(SpringFailureClassifier.kind(new RuntimeException("503 Service Unavailable")))
                .isInstanceOf(FailureKind.ProviderInternal.class);
    }

    @Test
    void unknownErrorIsProviderInternal() {
        assertThat(SpringFailureClassifier.kind(new IllegalStateException("kaputt")))
                .isInstanceOf(FailureKind.ProviderInternal.class);
    }
}
