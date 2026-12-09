package de.augmentia.oc.engine.arch;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_THROW_GENERIC_EXCEPTIONS;

/**
 * Mechanical architecture gates G-1…G-9 from qualitaet/02-architecture-pipeline.
 * Only production classes are inspected; fakes and tests are excluded.
 */
@AnalyzeClasses(packages = "de.augmentia.oc.engine",
        importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule s0DoesNotDependOnLaterStages = noClasses()
            .that().resideInAnyPackage("..core.model..", "..core.error..", "..core.json..",
                    "..core.pattern..", "..core.shell.scan..", "..core.port..")
            .should().dependOnClassesThat().resideInAnyPackage("..core.contract..", "..core.event..",
                    "..core.eval..", "de.augmentia.oc.engine.runtime..", "..adapter..");

    @ArchTest
    static final ArchRule s1DoesNotDependOnLaterStages = noClasses()
            .that().resideInAnyPackage("..core.contract..", "..core.event..")
            .should().dependOnClassesThat().resideInAnyPackage("..core.eval..",
                    "de.augmentia.oc.engine.runtime..", "..adapter..");

    @ArchTest
    static final ArchRule s2DoesNotDependOnLaterStages = noClasses()
            .that().resideInAnyPackage("..core.eval..")
            .should().dependOnClassesThat().resideInAnyPackage("de.augmentia.oc.engine.runtime..",
                    "..adapter..");

    /**
     * Wiring may depend on core contracts/ports, but never on runtime or adapters.
     * This closes the gap left by S0–S2, which do not include {@code core.wiring}.
     */
    @ArchTest
    static final ArchRule wiringDoesNotDependOnRuntimeOrAdapter = noClasses()
            .that().resideInAPackage("..core.wiring..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "de.augmentia.oc.engine.runtime..", "..adapter..");

    @ArchTest
    static final ArchRule runtimeDoesNotDependOnAdapters = noClasses()
            .that().resideInAPackage("..runtime..")
            .should().dependOnClassesThat().resideInAPackage("..adapter..");

    @ArchTest
    static final ArchRule adaptersDoNotDependOnRuntime = noClasses()
            .that().resideInAPackage("..adapter..")
            .should().dependOnClassesThat().resideInAPackage("de.augmentia.oc.engine.runtime..");

    /**
     * Provider clients (including the decision adapter) are leaf adapters:
     * they may use core contracts/ports and JDK HTTP, but not engine wiring or
     * higher runtime layers.
     */
    @ArchTest
    static final ArchRule providerClientsAreLeafAdapters = noClasses()
            .that().resideInAPackage("..runtime.provider.client..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "..core.wiring..", "..runtime.execution..", "..runtime.session..",
                    "..runtime.workflow..", "..runtime.tool..", "..adapter..");

    @ArchTest
    static final ArchRule adaptersAreOnlyUsedByWiring = noClasses()
            .that().resideOutsideOfPackage("..adapter..")
            .should().dependOnClassesThat().resideInAPackage("..adapter..");

    @ArchTest
    static final ArchRule noCyclesBetweenPackages = slices()
            .matching("de.augmentia.oc.engine.(*.*)..")
            .should().beFreeOfCycles();

    @ArchTest
    static final ArchRule javaSqlOnlyInSqlAdapter = noClasses()
            .that().resideOutsideOfPackages("..adapter.sql..", "..adapter.sqlite..")
            .should().accessClassesThat().resideInAPackage("java.sql..");

    @ArchTest
    static final ArchRule engineStaysFreeOfQuarkusAndHttp = noClasses()
            .that().resideInAPackage("de.augmentia.oc.engine..")
            .and().resideOutsideOfPackage("de.augmentia.oc.engine.http..")
            .should().dependOnClassesThat().resideInAnyPackage("io.quarkus..", "jakarta..",
                    "javax.ws.rs..", "org.jboss..", "com.fasterxml..", "io.smallrye..",
                    "org.eclipse.microprofile..", "de.augmentia.qoc.workflowrunner..",
                    "de.augmentia.oc.engine.http..");

    /** A-P6: LangChain4j stays in the engine-addons/langchain4j adapter module. */
    @ArchTest
    static final ArchRule engineHasNoLangChain4j = noClasses()
            .that().resideInAPackage("de.augmentia.oc.engine..")
            .should().dependOnClassesThat().resideInAnyPackage("dev.langchain4j..");

    @ArchTest
    static final ArchRule noImplSuffix = noClasses()
            .should().haveSimpleNameEndingWith("Impl");

    @ArchTest
    static final ArchRule noStandardStreams = NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS;

    @ArchTest
    static final ArchRule noGenericExceptions = NO_CLASSES_SHOULD_THROW_GENERIC_EXCEPTIONS;

    /**
     * Addon implementation classes. Packages that are shared between the core
     * and an addon (for example {@code runtime.tool.contrib} or
     * {@code runtime.tool.meta}) are enumerated class by class; only packages
     * that belong entirely to one addon are matched by prefix.
     */
    private static final java.util.Set<String> ADDON_PACKAGES = java.util.Set.of(
            "de.augmentia.oc.engine.runtime.tool.web.",
            "de.augmentia.oc.engine.runtime.tool.email.",
            "de.augmentia.oc.engine.runtime.tool.memory.",
            "de.augmentia.oc.engine.runtime.tool.agent.",
            "de.augmentia.oc.engine.runtime.tool.undo.");

    private static final java.util.Set<String> ADDON_CLASSES = java.util.Set.of(
            "de.augmentia.oc.engine.runtime.tool.contrib.WebToolContributor",
            "de.augmentia.oc.engine.runtime.tool.contrib.WorktreeToolContributor",
            "de.augmentia.oc.engine.runtime.tool.meta.WorktreeTool",
            "de.augmentia.oc.engine.runtime.guardrail.BuiltInGuardrailContributor",
            "de.augmentia.oc.engine.runtime.guardrail.BuiltInGuardrails",
            "de.augmentia.oc.engine.runtime.guardrail.GuardrailRulesLoader",
            "de.augmentia.oc.engine.runtime.guardrail.PiiRedactionHook",
            "de.augmentia.oc.engine.runtime.guardrail.YamlGuardrail",
            "de.augmentia.oc.engine.runtime.resilience.DecisionLoopDetector",
            "de.augmentia.oc.engine.runtime.resilience.DecisionTriageService",
            "de.augmentia.oc.engine.runtime.resilience.DefaultDecisionSupport",
            "de.augmentia.oc.engine.adapter.memory.InMemoryProvenanceStore",
            "de.augmentia.oc.engine.adapter.sql.AbstractJdbcProvenanceStore",
            "de.augmentia.oc.engine.adapter.sql.DefaultProvenanceStoreFactory",
            "de.augmentia.oc.engine.adapter.sql.SqlProvenanceStore",
            "de.augmentia.oc.engine.adapter.sqlite.SqliteProvenanceStore");

    private static final com.tngtech.archunit.base.DescribedPredicate<com.tngtech.archunit.core.domain.JavaClass>
            ADDON_IMPLEMENTATIONS = new com.tngtech.archunit.base.DescribedPredicate<>("addon implementation classes") {
                @Override
                public boolean test(com.tngtech.archunit.core.domain.JavaClass javaClass) {
                    String name = javaClass.getName();
                    if (ADDON_CLASSES.contains(name)) return true;
                    for (String prefix : ADDON_PACKAGES) {
                        if (name.startsWith(prefix)) return true;
                    }
                    return false;
                }
            };

    /**
     * No runtime class may statically reference an addon implementation so the
     * core engine jar stays free of addon classes (native-core profile).
     *
     * <p>The addon implementations themselves are excluded as subjects: they
     * may depend on each other, but no core runtime class may pull them in.
     * Some addon implementations share a package with core SPI types (for
     * example the guardrail registry), therefore the moved classes are listed
     * explicitly where a whole-package rule would overreach.</p>
     */
    @ArchTest
    static final ArchRule runtimeDoesNotDependOnAddons = noClasses()
            .that().resideInAPackage("de.augmentia.oc.engine.runtime..")
            .and(com.tngtech.archunit.base.DescribedPredicate.not(ADDON_IMPLEMENTATIONS))
            .should().dependOnClassesThat(ADDON_IMPLEMENTATIONS);

    /** Top-level port types are interfaces; nested records are fine. */
    @ArchTest
    static final ArchRule portsAreInterfaces = noClasses()
            .that().resideInAPackage("..core.port..")
            .and().haveNameNotMatching(".*\\$.*")
            .should().notBeInterfaces();
}
