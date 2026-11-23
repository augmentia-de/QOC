package de.augmentia.qoc.workflowrunner.policy;

import de.augmentia.qoc.workflowrunner.config.FactoryData;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Loads the central {@link ExecutionPolicy} through the factory fallback chain.
 *
 * <p>Resolution order (see {@code docs/factory/external-directory-spec.md} §5):
 * an explicitly configured path ({@code engine.policy.execution.path}), then
 * {@code <engine.factory.data-dir>/policies/execution_policy.yaml}, then the
 * classpath resource {@code /policy/execution_policy.yaml}, and finally the
 * built-in defaults. A missing file is never an error.</p>
 */
public final class ExecutionPolicyLoader {

    static final String FILE_NAME = "execution_policy.yaml";
    static final String KIND = "policies";
    static final String CLASSPATH = "/policy/execution_policy.yaml";

    private ExecutionPolicyLoader() {}

    /** Loads the policy from the config directory, falling back to classpath and defaults. */
    public static ExecutionPolicy load() {
        return load(FactoryData.fromConfig());
    }

    /** Loads the policy for a given external directory. */
    public static ExecutionPolicy load(FactoryData data) {
        Optional<InputStream> in = data.open(KIND, FILE_NAME, CLASSPATH);
        if (in.isEmpty()) return ExecutionPolicy.defaults();
        try (InputStream stream = in.get()) {
            return ExecutionPolicy.load(stream);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read execution policy: " + e.getMessage(), e);
        }
    }
}
