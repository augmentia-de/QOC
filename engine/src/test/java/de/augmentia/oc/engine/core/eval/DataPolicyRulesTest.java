package de.augmentia.oc.engine.core.eval;

import de.augmentia.oc.engine.core.contract.permission.DataPolicy;
import de.augmentia.oc.engine.core.contract.permission.DataPolicyEffect;
import de.augmentia.oc.engine.core.model.SessionId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class DataPolicyRulesTest {

    @Test
    void allowByDefault() {
        DataPolicy policy = new DataPolicyRules(java.util.List.of());
        var decision = policy.evaluate(null, "agent", "shell", "resource", "output");
        assertEquals(DataPolicyEffect.ALLOW, decision.effect());
    }

    @Test
    void denyRule() {
        DataPolicyRules.Rule rule = new DataPolicyRules.Rule("shell", "*", DataPolicyEffect.DENY, "blocked");
        DataPolicy policy = new DataPolicyRules(java.util.List.of(rule));
        var decision = policy.evaluate(null, "agent", "shell", "resource", "output");
        assertEquals(DataPolicyEffect.DENY, decision.effect());
        assertEquals("blocked", decision.reason());
    }

    @Test
    void filterRule() {
        DataPolicyRules.Rule rule = new DataPolicyRules.Rule("read", "*", DataPolicyEffect.FILTER, "filtered");
        DataPolicy policy = new DataPolicyRules(java.util.List.of(rule));
        var decision = policy.evaluate(null, "agent", "read", "resource", "output");
        assertEquals(DataPolicyEffect.FILTER, decision.effect());
    }

    @Test
    void loadFromFile(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("rules.json");
        Files.writeString(file, "[{\"tool\":\"shell\",\"resource\":\"*\",\"effect\":\"DENY\",\"reason\":\"no shell\"}]");
        DataPolicy policy = DataPolicyRules.load(file);
        var decision = policy.evaluate(null, "agent", "shell", "resource", "output");
        assertEquals(DataPolicyEffect.DENY, decision.effect());
    }

    @Test
    void loadMissingFileReturnsAllowAll() {
        DataPolicy policy = DataPolicyRules.load(Path.of("/nonexistent/rules.json"));
        var decision = policy.evaluate(null, "agent", "shell", "resource", "output");
        assertEquals(DataPolicyEffect.ALLOW, decision.effect());
    }

    @Test
    void wildcardMatching() {
        DataPolicyRules.Rule rule = new DataPolicyRules.Rule("shell", "secret*", DataPolicyEffect.DENY, "secret");
        DataPolicy policy = new DataPolicyRules(java.util.List.of(rule));
        var decision = policy.evaluate(null, "agent", "shell", "secret-file", "output");
        assertEquals(DataPolicyEffect.DENY, decision.effect());
        var decision2 = policy.evaluate(null, "agent", "shell", "public-file", "output");
        assertEquals(DataPolicyEffect.ALLOW, decision2.effect());
    }
}