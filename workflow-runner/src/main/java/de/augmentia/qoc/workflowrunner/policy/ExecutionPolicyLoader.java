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

    /** System property for an explicit policy path. */
    public static final String PATH_PROPERTY = "engine.policy.execution.path";
    /** Environment counterpart of {@link #PATH_PROPERTY}. */
    public static final String PATH_ENV = "ENGINE_POLICY_EXECUTION_PATH";

    static final String FILE_NAME = "execution_policy.yaml";
    static final String KIND = "policies";
    static final String CLASSPATH = "/policy/execution_policy.yaml";

    private ExecutionPolicyLoader() {}

    /** Loads the policy from configuration, falling back to the classpath and defaults. */
    public static ExecutionPolicy load() {
        return load(FactoryData.fromConfig());
    }

    /**
     * Loads the policy for a given external directory.
     *
     * @param data resolver for the external directory
     * @return the loaded policy, or the built-in defaults when nothing is found
     */
    public static ExecutionPolicy load(FactoryData data) {
        Optional<InputStream> in = data.open(KIND, FILE_NAME, CLASSPATH, explicitPaths());
        if (in.isEmpty()) return ExecutionPolicy.defaults();
        try (InputStream stream = in.get()) {
            return ExecutionPolicy.load(stream);
        } catch (IOException e) {
            // A corrupt policy is not silently ignored: the operator asked for
            // this file, so the failure must surface rather than degrade.
            throw new IllegalStateException("Cannot read execution policy: " + e.getMessage(), e);
        }
    }

    /**
     * Loads the policy and records where it came from.
     *
     * <p>The source is returned for diagnostics ("which policy is active?")
     * without making the policy itself carry that information.</p>
     */
    public static Loaded loadWithSource(FactoryData data) {
        List<Path> explicit = explicitPaths();
        Optional<InputStream> in = data.open(KIND, FILE_NAME, CLASSPATH, explicit);
        if (in.isEmpty()) {
            return new Loaded(ExecutionPolicy.defaults(), Source.DEFAULTS);
        }
        Source source = sourceOf(data, explicit);
        try (InputStream stream = in.get()) {
            return new Loaded(ExecutionPolicy.load(stream), source);
        } catch (IOException e) {
            // A corrupt policy is not silently ignored: the operator asked for
            // this file, so the failure must surface rather than degrade.
            throw new IllegalStateException("Cannot read execution policy: " + e.getMessage(), e);
        }
    }

    private static Source sourceOf(FactoryData data, List<Path> explicit) {
        for (Path path : explicit) {
            if (path != null && java.nio.file.Files.isReadable(path)) return Source.EXPLICIT;
        }
        Path external = data.dataDir() == null ? null : data.dataDir().resolve(KIND).resolve(FILE_NAME);
        if (external != null && java.nio.file.Files.isReadable(external)) return Source.EXTERNAL_DIRECTORY;
        return Source.CLASSPATH;
    }

    private static List<Path> explicitPaths() {
        String configured = FactoryData.read(PATH_PROPERTY, PATH_ENV);
        if (configured == null || configured.isBlank()) return List.of();
        List<Path> paths = new ArrayList<>(1);
        for (String part : configured.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) paths.add(Path.of(trimmed));
        }
        return paths;
    }

    /** Where an artefact was resolved from. */
    public enum Source { EXPLICIT, EXTERNAL_DIRECTORY, CLASSPATH, DEFAULTS }

    /** Policy plus its provenance, for diagnostics and startup logging. */
    public record Loaded(ExecutionPolicy policy, Source source) {
        public Loaded {
            if (policy == null) policy = ExecutionPolicy.defaults();
            if (source == null) source = Source.DEFAULTS;
        }
    }
}
