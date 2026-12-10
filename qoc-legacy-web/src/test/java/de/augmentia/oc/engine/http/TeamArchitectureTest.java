package de.augmentia.oc.engine.http;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Enforces the module boundaries of the optional team module. The scan
 * includes both package roots so the rules cannot pass vacuously when only the
 * app module is on the classpath.
 */
@AnalyzeClasses(packages = {"de.augmentia.qoc", "de.augmentia.oc.engine"},
        importOptions = ImportOption.DoNotIncludeTests.class)
class TeamArchitectureTest {

    @ArchTest
    static final ArchRule engine_does_not_depend_on_team =
            noClasses().that().resideInAnyPackage(
                            "de.augmentia.oc.engine.core..",
                            "de.augmentia.oc.engine.runtime..",
                            "de.augmentia.oc.engine.adapter..")
                    .should().dependOnClassesThat()
                    .resideInAnyPackage("de.augmentia.qoc.team..");

    @ArchTest
    static final ArchRule workflow_does_not_depend_on_team =
            noClasses().that().resideInAPackage("de.augmentia.qoc.workflowrunner..")
                    .should().dependOnClassesThat()
                    .resideInAnyPackage("de.augmentia.qoc.team..");

    @ArchTest
    static final ArchRule app_uses_only_team_api =
            noClasses().that().resideInAPackage("de.augmentia.oc.engine.http..")
                    .should().dependOnClassesThat()
                    .resideInAnyPackage(
                            "de.augmentia.qoc.team.store..",
                            "de.augmentia.qoc.team.domain..",
                            "de.augmentia.qoc.team.app..",
                            "de.augmentia.qoc.team.adapter..",
                            "de.augmentia.qoc.team.workflow..",
                            "de.augmentia.qoc.team.quarkus..");

    @ArchTest
    static final ArchRule team_core_does_not_depend_on_host =
            noClasses().that().resideInAnyPackage(
                            "de.augmentia.qoc.team.api..",
                            "de.augmentia.qoc.team.port..",
                            "de.augmentia.qoc.team.store..",
                            "de.augmentia.qoc.team.domain..",
                            "de.augmentia.qoc.team.app..",
                            "de.augmentia.qoc.team.adapter..",
                            "de.augmentia.qoc.team.workflow..")
                    .should().dependOnClassesThat()
                    .resideInAnyPackage("jakarta..", "io.quarkus..", "javax.ws.rs..");

    @ArchTest
    static final ArchRule team_quarkus_does_not_depend_on_app =
            noClasses().that().resideInAPackage("de.augmentia.qoc.team.quarkus..")
                    .should().dependOnClassesThat()
                    .resideInAPackage("de.augmentia.oc.engine.http..")
                    .allowEmptyShould(true);

    @ArchTest
    static final ArchRule only_factories_are_public_in_impl =
            classes().that().resideInAnyPackage(
                            "de.augmentia.qoc.team.app..",
                            "de.augmentia.qoc.team.adapter..")
                    .and().haveSimpleNameNotEndingWith("Factory")
                    .should().notBePublic()
                    .allowEmptyShould(true);

    @ArchTest
    static final ArchRule team_api_imports_no_host_framework =
            noClasses().that().resideInAnyPackage(
                            "de.augmentia.qoc.team.api..",
                            "de.augmentia.qoc.team.port..")
                    .should().dependOnClassesThat()
                    .resideInAnyPackage("jakarta..", "io.quarkus..", "javax.ws.rs..",
                            "com.fasterxml.jackson..", "java.sql..", "org.flywaydb..",
                            "de.augmentia.qoc.team.app..", "de.augmentia.qoc.team.adapter..",
                            "de.augmentia.qoc.team.domain..", "de.augmentia.qoc.team.store..");
}
