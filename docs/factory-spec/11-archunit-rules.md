# 11 — Architektur-Fitness-Tests (ArchUnit)

> **Status:** 8 Regeln spezifiziert · **1** Regel im Scaffold-Template erzeugt
> **Quelle der Wahrheit:**
> `qoc-config/templates/spring-boot-service/src/test/java/{{basePackagePath}}/ArchitectureTest.java.tmpl`,
> [`docs/temp/factory/best_practice_regeln_und_quality_gate_konfiguration_*.md`](../temp/factory/best_practice_regeln_und_quality_gate_konfiguration_java_maven_jpa_kafka_quarkus_spring_boot.md),
> [`GateArchitectureAndQuality.java`](../../workflow-runner/src/main/java/de/augmentia/qoc/workflowrunner/factory/gate/GateArchitectureAndQuality.java)
> **Lesereihenfolge:** nach [10 Quality Gates](10-quality-gates.md)
> **Abhängig:** [10](10-quality-gates.md) (Gate 5 ruft die Regeln auf)

## 1. Warum ArchUnit?

ArchUnit macht Architektur **ausführbar**. Regeln sind damit:

- deterministisch (kein LLM),
- im Repo versioniert,
- im Gate 5 der Verification-Kaskade verpflichtend,
- für Agenten **verboten zu ändern**
  (`protected_build_paths: src/test/**/archunit/**`).

## 2. Die 8 Regeln

Alle Regeln laufen in
`EnterpriseArchitectureFitnessTest.java` (Klassenname historisch; das
Scaffold-Template heißt `ArchitectureTest`). Import-Option:
`DO_NOT_INCLUDE_TESTS`.

### R1 — Saubere Schichtabhängigkeiten

```java
layeredArchitecture()
  .consideringAllDependencies()
  .layer("API").definedBy("..api..", "..rest..", "..messaging..")
  .layer("Application").definedBy("..application..", "..service..")
  .layer("Domain").definedBy("..domain..")
  .layer("Persistence").definedBy("..persistence..", "..repository..")
  .whereLayer("API").mayNotBeAccessedByAnyLayer()
  .whereLayer("Domain").mayOnlyBeAccessedByLayers("Application", "Persistence", "API");
```

**Ziel:** `api → application → domain`; Persistenz nur über Application.
Verstoß → `ERR_ARCHUNIT_VIOLATION`.

### R2 — Keine zyklischen Paketabhängigkeiten

```java
slices().matching("com.enterprise.service.(*)..")
  .should().beFreeOfCycles();
```

**Ziel:** keine Zyklen zwischen Top-Level-Paketen. Verstoß →
`ERR_CIRCULAR_DEPS` (NON_RETRYABLE) bzw. `ERR_ARCHUNIT_VIOLATION`.

### R3 — Keine Field Injection

```java
noFields()
  .should().beAnnotatedWith("org.springframework.beans.factory.annotation.Autowired")
  .orShould().beAnnotatedWith("jakarta.inject.Inject");
```

**Ziel:** Constructor Injection (Testbarkeit, Immutability).
Verstoß → `ERR_ARCHUNIT_VIOLATION`.

### R4 — Kein `System.out`/`System.err`

```java
noClasses().should().accessClassesThat().belongToAnyOf(System.class);
```

**Ziel:** strukturiertes Logging (SLF4J/JBoss Logging).
Verstoß → `ERR_ARCHUNIT_VIOLATION`.

> R3 und R4 sind im Spec-Dokument zu einem Test
> (`forbid_field_injection_and_system_out`) zusammengefasst, technisch aber
> zwei Regeln. Diese Datei zählt sie getrennt.

### R5 — JPA-Entities nicht in der API-Schicht

```java
noClasses().that().resideInAPackage("..api..")
  .should().dependOnClassesThat().areAnnotatedWith(jakarta.persistence.Entity.class);
```

**Ziel:** DTOs/Records an API-Grenzen; verhindert
`LazyInitializationException` und Leaking der Persistenz.
Verstoß → `ERR_ARCHUNIT_VIOLATION`.

### R6 — JPA-Collections LAZY

```java
fields().that().areDeclaredInClassesThat().areAnnotatedWith(Entity.class)
  .and().areAnnotatedWith(OneToMany.class)
  .or().areAnnotatedWith(ManyToMany.class)
  .should().notBeAnnotatedWith(FetchType.EAGER); // via Custom Condition
```

**Ziel:** kein EAGER-Fetching (N+1-/Join-Kaskaden).
Verstoß → `ERR_ARCHUNIT_VIOLATION`, im Gate zusätzlich
`ERR_N_PLUS_ONE_QUERY` (Query-Counter, Stufe 3).

### R7 — Transaktionen nur in der Application-Schicht

```java
noClasses().that().resideInAPackage("..rest..")
  .should().beAnnotatedWith(jakarta.transaction.Transactional.class)
  .orShould().beAnnotatedWith("org.springframework.transaction.annotation.Transactional");
```

**Ziel:** `@Transactional` gehört in `application`, nicht in Controller.
Verstoß → `ERR_ARCHUNIT_VIOLATION`.

### R8 — Kafka-Consumer sind dünne Adapter

```java
classes().that().haveSimpleNameEndingWith("Consumer")
  .or().haveSimpleNameEndingWith("Listener")
  .should().resideInAPackage("..messaging..")
  .andShould().onlyDependOnClassesThat().resideInAnyPackage(
      "..messaging..", "..application..", "..domain..",
      "java..", "org.apache.kafka..",
      "org.eclipse.microprofile.reactive.messaging..",
      "org.springframework.kafka..");
```

**Ziel:** Consumer delegieren an Application, kein direkter Repository-Zugriff.
Verstoß → `ERR_ARCHUNIT_VIOLATION`.

### Bonus — Keine Legacy-`javax.*`-Namespaces

Im Spec-Dokument als zusätzliche Regel geführt:

```java
noClasses().should().dependOnClassesThat().resideInAnyPackage(
    "javax.persistence..", "javax.servlet..", "javax.validation..");
```

**Ziel:** Jakarta EE (`jakarta.*`) für Spring Boot 3.5+ und Quarkus 3+.
Verstoß → `ERR_ARCHUNIT_VIOLATION`.

> Damit sind es **9** technische Regeln, die als **8 Testmethoden** gruppiert
> werden (R3+R4 in einer Methode). Diese Zählweise wird hier transparent
> gemacht, damit „8 Regeln" und der Code zusammenpassen.

## 3. Paketkonventionen

Die Regeln setzen folgende Paketnamen voraus:

| Layer | Pakete |
|---|---|
| API | `..api..`, `..rest..`, `..messaging..` |
| Application | `..application..`, `..service..` |
| Domain | `..domain..` |
| Persistence | `..persistence..`, `..repository..` |
| Config/Infra | `..config..`, `..infrastructure..` (nur wenn im `target_packages`) |

Der Slicer muss `..config..`/`..infrastructure..` **explizit** in
`target_packages` aufnehmen, wenn ein Inkrement sie braucht
([05](05-workflow-overview.md)).

## 4. Zusammenspiel mit den Gates

```
sub_verification_cascade
  └─ gate5 (gate_architecture_and_quality)
       ├─ archunit_command  → mvn -Dtest=EnterpriseArchitectureFitnessTest test
       ├─ CloneDetector      → neue Blöcke ≥ 5 Zeilen
       ├─ Smell-Zähler       → Design 0 / Implementation ≤ 2
       └─ Empty-Catch-Check
```

**Inputs (mcpArgs):** `archunit_command` oder `run_archunit: true`,
`source_paths[]`, `clone_min_lines`, `max_new_design_smells`,
`max_new_implementation_smells`.

**Output:** `gate_status`, `failed_stage` (`archunit`/`quality`),
`diagnostics[]`, `metrics` (flach).

## 5. Scaffold-Template (Ist-Stand)

Das aktuell erzeugte Template enthält **nur R1** in reduzierter Form:

```java
@AnalyzeClasses(packages = "{{{basePackage}}}")
public class ArchitectureTest {
    @ArchTest
    static final ArchRule domain_must_not_depend_on_spring =
        noClasses().that().resideInAPackage("..domain..")
          .should().dependOnClassesThat().resideInAnyPackage("org.springframework..")
          .allowEmptyShould(true);
}
```

**Lücke:** R2–R8 werden nicht generiert. Der Domain Builder darf Tests nicht
ändern, also bleiben die Regeln dauerhaft abwesend, wenn das Template sie
nicht liefert.

### 5.1 Empfohlene Template-Erweiterung

1. Vollständige `EnterpriseArchitectureFitnessTest`-Klasse mit R1–R8.
2. `archunit-junit5`-Dependency im `pom.xml.tmpl`.
3. `@AnalyzeClasses(packages = "{{{basePackage}}}")` + `ImportOption.DO_NOT_INCLUDE_TESTS`.
4. Regelnamen exakt wie in dieser Datei (damit Diagnostics zuordenbar sind).

## 6. Best Practices

| # | Praxis | Begründung |
|---|---|---|
| 1 | `allowEmptyShould(true)` nur bei optionalen Layern | verhindert falsch-grüne Tests in leeren Modulen |
| 2 | `DO_NOT_INCLUDE_TESTS` | Testcode darf Architekturregeln nicht verletzen müssen |
| 3 | Regeln als `static final ArchRule` | wiederverwendbar, benannt, einzeln zitierbar |
| 4 | Diagnose-Name = Regelname | Gate mappt `failed_stage`/Diagnostics |
| 5 | Keine `@Disabled` | von Gate 1 verboten (Reward Hacking) |
| 6 | Regeln versioniert im Repo, nicht im Prompt | deterministisch, auditierbar |
| 7 | Layer-Namen aus dem Template ableiten | keine Magic Strings im Agenten-Prompt |

## 7. Bekannte Abweichungen

| Punkt | Ist | Soll |
|---|---|---|
| Template-Regeln | 1 von 8 | 8 von 8 |
| Klassenname | `ArchitectureTest` | `EnterpriseArchitectureFitnessTest` (Spec) |
| `@ArchTest` vs. `@Test` | Template nutzt `@ArchTest` | Spec nutzt `@Test` + `ClassFileImporter` |
| R6 EAGER-Check | Pseudo-Code (Custom Condition) | echte `ArchCondition` |
| Quarkus-Varianten | Spring-Pakete hartkodiert | Framework-abhängige Regel-Sets |
