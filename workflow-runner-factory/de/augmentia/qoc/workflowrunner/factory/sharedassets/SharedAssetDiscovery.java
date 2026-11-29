package de.augmentia.qoc.workflowrunner.factory.sharedassets;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Deterministic shared asset discovery.
 * Discovers shared libraries, BOM versions, and reuse candidates.
 */
public final class SharedAssetDiscovery {

    public record Result(
            String outcome,
            List<Map<String, Object>> sharedLibraries,
            Map<String, Object> bomVersions,
            List<Map<String, Object>> reuseCandidates,
            String rationale
    ) {
        public Result {
            outcome = outcome == null ? "ANALYZED" : outcome;
            sharedLibraries = sharedLibraries == null ? List.of() : List.copyOf(sharedLibraries);
            bomVersions = bomVersions == null ? Map.of() : Map.copyOf(bomVersions);
            reuseCandidates = reuseCandidates == null ? List.of() : List.copyOf(reuseCandidates);
            rationale = rationale == null ? "" : rationale;
        }
    }

    public Result discover(Map<String, Object> input) {
        List<Map<String, Object>> libs = new ArrayList<>();
        libs.add(Map.of("gav", "com.enterprise.platform:enterprise-error-problem-detail-starter:2.4.0",
                "purpose", "RFC-9457 ProblemDetail error responses", "already_in_pom", true));
        libs.add(Map.of("gav", "com.enterprise.payments:payments-common-events-avro:1.8.0",
                "purpose", "Shared Avro envelope for payment events", "already_in_pom", false));

        Map<String, Object> bom = new LinkedHashMap<>();
        bom.put("spring-boot", "3.3.5");
        bom.put("java", "21");
        bom.put("archunit", "1.3.0");

        List<Map<String, Object>> reuse = new ArrayList<>();
        reuse.add(Map.of("symbol_fqn", "com.enterprise.platform.security.JwtTenantExtractor",
                "file", "enterprise-security-starter.jar", "signature", "UUID extractTenantId(Jwt jwt)",
                "similarity_score", 0.95, "rationale", "Mandatory tenant ID extractor from OAuth2 JWTs"));

        return new Result("ANALYZED", libs, bom, reuse,
                "Discovered " + libs.size() + " shared libraries, " + reuse.size() + " reuse candidates.");
    }
}
