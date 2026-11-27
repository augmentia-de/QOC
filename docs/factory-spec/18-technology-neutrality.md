# 18 — Technologiefreiheit: Weg, Phasen, Patches

> **Status:** Analyse abgeschlossen (2026-11-27), **keine Umsetzung** — dieses
> Dokument ist ein Umsetzungsplan, kein Ist-Bericht.
> **Quelle der Wahrheit:** die im Text genannten Dateien mit Zeilennummern
> **Lesereihenfolge:** nach [05](05-workflow-overview.md), [08](08-deterministic-nodes.md),
> [10](10-quality-gates.md), [15](15-configuration.md)
> **Abhängig:** [06](06-agent-definitions.md), [13](13-subworkflows.md), [16](16-blocker-recovery.md)

## 0. Ziel und Definition

**Technologiefrei** heißt: der Fabrik-Code kennt weder Maven noch Gradle, weder
Spring noch Quarkus noch plain Java, weder Flyway noch Liquibase. Alles
Technologiespezifische ist **Konfiguration** (YAML/JSON) oder **Template-Inhalt**
(`.tmpl`-Dateien).

Drei Ebenen sind zu trennen — sie haben unterschiedliche Kopplungsgrade:

| Ebene | Kopplung heute | Ziel | Aufwand |
|---|---|---|---|
| **LLM-Provider** | Port/Adapter, sauber | nichts zu tun | — |
| **Build-Tool** | Erkennung generisch, Schutz + Spezialkommandos Maven-only | Profil-getrieben | 4 Patches |
| **Zielplattform** | Template + ArchUnit + Agent-Prompts | Profil-getrieben | 2 Phasen |

**Nicht-Ziel:** ein universeller Generator, der für jede Plattform Code
erzeugt. Das Template bleibt die einzige Stelle, an der Plattformwissen steht.

---

## 1. Ist-Befund: die Kopplungskarte

Alle Zeilennummern gegen den Stand `6135f06e` vom 2026-11-27 geprüft.

### 1.1 Hartkodierte Technologie im Java-Code

| # | Datei:Zeile | Hartkodiert | Konfigurationsweg | Genutzt? |
|---|---|---|---|---|
| K1 | `Scaffolder.java:184-191` | `java_version=21`, `quarkus_platform_version=3.40.1.1`, `quarkus_version=3.40.1`, `archunit_version=1.3.0` | `bom_versions` überschreibt | teilweise |
| K2 | `GateCompileAndUnit.java:33` | `"mvn test"` | `mcpArgs.command` | ja |
| K3 | `GateCompileAndUnit.java:34` | `"gradle test"` | `mcpArgs.command` | ja |
| K4 | `GatePersistenceAndIntegration.java:39` | `"mvn -q flyway:migrate -Dflyway.dryRunOutput"` | `mcpArgs.flyway_command` | ja |
| K5 | `GateArchitectureAndQuality.java:31` | `"mvn -q test -Dtest=ArchitectureTest"` | `mcpArgs.archunit_command` | ja |
| K6 | `GateSecuritySupplyChain.java:31` | `["src", ".", "pom.xml", "application.properties"]` | `mcpArgs.secret_scan_paths` | ja |
| K7 | **`PatchApplier.java:306`** | `if ("pom.xml".equals(segment)) return "blocked build file"` | — | **nein** |
| K8 | **`FactoryPolicy.java:61`** | `List.of("pom.xml","**/pom.xml","src/test/**/archunit/**")` | `factory-policy.yaml: test_integrity.protected_build_paths` | **nur Default** |
| K9 | `TestIntegritySnapshot.java:223` | Maven-Parser (Surefire/Failsafe) | — | hartkodiert |
| K10 | `TestIntegritySnapshot.java:247` | Gradle-Parser | — | hartkodiert |
| K11 | `TestIntegritySnapshot.java:113` | `sourceSets = ["src/test"]` | `mcpArgs.test_source_sets` | ja |

### 1.2 Die zentrale Fehlstellung

`FactoryPolicy` hat genau **einen** fachlichen Konsumenten:

```
PolicyRiskClassifier.java:23   FactoryPolicy.load(FactoryData.fromConfig())
```

(Die zweite Fundstelle von `FactoryPolicy.load` ist die Definition selbst,
`FactoryPolicy.java:72`.)

Damit sind die Abschnitte `test_integrity`, `code_quality`, `security_gates`,
`persistence_gates` der `factory-policy.yaml` **tote Konfiguration**: sie werden
geparst (`FactoryPolicy.parse`) und danach weggeworfen, weil die Verbraucher
(`PatchApplier`, `GateTestIntegrity`, `GateSecuritySupplyChain`) die Policy gar
nicht kennen.

**Folge heute:** `build.gradle` und `build.gradle.kts` sind **nicht** durch den
Hard-Policy-Guard geschützt. Ein Agent darf die Build-Datei eines
Gradle-Projekts verändern — bei Maven ist genau das blockiert.

### 1.3 Was bereits gut getrennt ist

**Der LLM-Provider.** `engine/src/main/java/.../provider/ProviderAdapter.java`
ist ein `@FunctionalInterface` mit einer Methode. `langchain4j` erscheint nur in
`quarkus/pom.xml` und drei Dateien unter `quarkus/`:

```
quarkus/src/main/java/de/augmentia/oc/quarkus/Assistant.java
quarkus/src/main/java/de/augmentia/oc/engine/http/LangChain4jProviderAdapter.java
quarkus/src/main/java/de/augmentia/oc/engine/http/ProviderProducer.java
```

`workflow-runner` und `engine` enthalten **null** `dev.langchain4j`-Importe.
Wechsel des LLM-Frameworks = eine neue `ProviderAdapter`-Implementierung.

**Der Scaffolder.** Er rendert Dateien und kennt keine Plattform. Die gesamte
Plattform steckt im Template-Verzeichnis.

**Die Gate-Kommandos.** Alle vier sind per `mcpArgs` überschreibbar
(`GateOptions.from()` merged Node-`mcpArgs` über den Input).

### 1.4 Die stille Lücke: Subworkflow-Optionen

`DefaultNodeDispatcher.java:420`:

```java
WorkflowExecution execution = executor.executeRun(
        expanded, input == null ? "" : input, principal);
```

`handleSubworkflow` reicht **keine Optionen** durch. `sub_verification_cascade.json`
hat eigene `mcpArgs` pro Gate:

```jsonc
gate2 | gate_compile_and_unit          | {"timeout_seconds": 300}
gate3 | gate_persistence_and_integration | {"max_queries_per_operation": 5}
gate5 | gate_architecture_and_quality  | {"max_new_design_smells": 0, …}
```

Für einen Technologiewechsel heißt das: man muss **die Subworkflow-Datei
editieren**, nicht den aufrufenden Node. Bei `n_verify` ist das die einzige
Stelle, an der die 6-Stufen-Kaskade konfigurierbar wäre.

---

## 2. Die ArchUnit-Falle (vor allen Phasen lesen)

`templates/spring-boot-service/src/test/java/{{basePackagePath}}/ArchitectureTest.java.tmpl`
importiert:

```java
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.OneToMany;
import jakarta.transaction.Transactional;
```

und nutzt `org.springframework.beans.factory.annotation.Autowired` in Regel R3.

**Konsequenz:** ein plain-Java-Projekt, das diese Datei mitkopiert, **kompiliert
nicht**. `n_fast_probe` (`mvn test`) meldet `FAIL` — obwohl der Anwendungscode
korrekt ist. Der Lauf geht in `n_build_loop` zurück und der Agent versucht, einen
Compiler-Fehler zu beheben, der im Testtemplate liegt.

**Regel daraus:** die ArchUnit-Testdatei gehört **vollständig ins Template**,
nie in Generator-Code. Sie ist plattformspezifisch und muss pro Template
variieren. Das ist heute korrekt gelöst — begrenzt aber die Reichweite von
Konfiguration: **ohne neues Template gibt es keinen Technologiewechsel.**

---

## 3. Phase 0 — Sofortmaßnahmen, null Codezeilen

Diese Phase ist vollständig rückholbar und braucht keinen Build.

### 0.1 Template wählen

```jsonc
// n_scaffold.data.mcpArgs
{
  "template_id": "plain-java-service",        // statt "spring-boot-service"
  "service_name": "…",
  "base_package": "…",
  "workspace_path": "…",
  "template_root": "/data/qoc-config/templates",
  "bom_versions": { "java_version": "21" }
}
```

Neues Verzeichnis: `factory/config/templates/plain-java-service/` mit
`pom.xml.tmpl` (oder `build.gradle.kts.tmpl`), `README.md.tmpl`,
`Application.java.tmpl`, `ArchitectureTest.java.tmpl` **ohne** JPA/Spring-Importe.

### 0.2 Gate-Kommandos überschreiben

```jsonc
// n_fast_probe.data.mcpArgs
{ "workspace_path": "…", "command": "./gradlew test" }
```

### 0.3 Policy-eigene Gates abschalten

`sub_verification_cascade.json` → `gate3.mcpArgs`:

```jsonc
{ "require_flyway": false }    // GatePersistenceAndIntegration.java:34
```

`gate5.mcpArgs`:

```jsonc
{ "run_archunit": false }      // GateArchitectureAndQuality.java:30, Default bereits false
```

`gate6.mcpArgs`:

```jsonc
{ "secret_scan_paths": ["src", "build.gradle.kts", "application.properties"] }
```

### 0.4 Grenze von Phase 0

Phase 0 reicht für **einen** Technologiewechsel, aber:

- `protected_build_paths` wirkt nicht (K7/K8) → Gradle-Build-Datei ungeschützt
- Subworkflow-`mcpArgs` müssen in der Subworkflow-Datei stehen (1.4)
- `Scaffolder`-Versionen bleiben Quarkus-lastig (K1)
- Maven/Gradle-Erkennung ist zweimal implementiert (K9/K10) und driftet

Deshalb Phase 1.

---

## 4. Phase 1 — Konfigurationslücken schließen

Vier Patches, jeder unabhängig lauffähig und einzeln rückholbar.

### Patch 1.1 — `PatchApplier` an die Policy binden

**Datei:** `workflow-runner/src/main/java/.../factory/patch/PatchApplier.java`

**Ist (Zeile 300-312):**

```java
/** Returns {@code null} when the path is allowed by the hard policy. */
private static String hardPolicyViolation(String path) {
    String lower = path.toLowerCase(Locale.ROOT);
    String[] segments = lower.split("/");
    for (String segment : segments) {
        if ("pom.xml".equals(segment)) {
            return "blocked build file: " + path;
        }
        if (BLOCKED_DIRECTORIES.contains(segment)) {
            return "blocked policy directory: " + path;
        }
    }
    // …
}
```

**Soll:**

```java
private static String hardPolicyViolation(String path, List<String> protectedBuildPaths) {
    String lower = path.toLowerCase(Locale.ROOT);
    String[] segments = lower.split("/");
    for (String segment : segments) {
        if (matchesAnyProtectedBuildPath(protectedBuildPaths, path)) {
            return "blocked build file: " + path;
        }
        if (BLOCKED_DIRECTORIES.contains(segment)) {
            return "blocked policy directory: " + path;
        }
    }
    // …
}

/** Glob-Match wie in {@link java.nio.file.FileSystem#getPathMatcher}. */
private static boolean matchesAnyProtectedBuildPath(List<String> globs, String path) {
    if (globs == null || globs.isEmpty()) return false;
    Path candidate = Path.of(path);
    for (String glob : globs) {
        if (glob == null || glob.isBlank()) continue;
        try {
            if (FileSystems.getDefault().getPathMatcher("glob:" + glob).matches(candidate)) {
                return true;
            }
        } catch (RuntimeException ignored) {
            // Ungültiger Glob darf den Guard nicht abschalten.
        }
    }
    return false;
}
```

**Aufrufer:** `apply(...)` lädt die Policy einmalig und reicht die Liste durch:

```java
FactoryPolicy policy = FactoryPolicy.load(FactoryData.fromConfig());
// …
String violation = hardPolicyViolation(relativePath,
        policy.testIntegrity().protectedBuildPaths());
```

**YAML ergänzen** (`factory/config/policies/factory-policy.yaml`):

```yaml
test_integrity:
  protected_build_paths:
    - "pom.xml"
    - "**/pom.xml"
    - "build.gradle"
    - "build.gradle.kts"
    - "settings.gradle"
    - "settings.gradle.kts"
    - "gradle/wrapper/**"
    - "gradle/libs.versions.toml"
    - ".mvn/wrapper/**"
    - "src/test/**/archunit/**"
```

**Risiko:** `PatchApplier` bekommt eine neue Abhängigkeit auf `FactoryData`.
Fällt der Load aus, greift `FactoryPolicy.defaults()` — der Guard bleibt aktiv,
nur ohne Gradle-Pfade. Akzeptabel.

**Test:** `PatchApplierGuardTest` erweitern — `build.gradle` muss bei
konfigurierter Liste blockiert werden, vorher nicht.

---

### Patch 1.2 — `TestIntegritySnapshot` aus der Policy speisen

**Datei:** `workflow-runner/src/main/java/.../factory/testintegrity/TestIntegritySnapshot.java`

**Ist (Zeile 113-120):**

```java
List<String> sourceSets = new ArrayList<>();
if (testSourceSets == null || testSourceSets.isEmpty()) {
    sourceSets.add("src/test");
} else {
    // …
}
```

`src/test` ist der Maven/Gradle-Default — für Gradle mit eigenem Layout
(`sourceSets { test { java.srcDirs = ['test'] } }`) falsch.

**Soll:** `testSourceSets` aus dem Profil (Phase 3) lesen, `src/test` nur als
letzten Fallback behalten.

**Ist (Zeile 218-275):** Maven-Parser und Gradle-Parser stehen nebeneinander und
prüfen nur, ob die jeweilige Datei existiert. Bei einem Projekt mit **beiden**
Dateien (Hybrid, Migration) werden beide geparst und die Excludes gemischt.

**Soll:** nur die Datei des **erkannten** Build-Tools parsen (siehe Phase 2).

---

### Patch 1.3 — `GatePersistenceAndIntegration`: fail-closed statt fail-open

**Datei:** `workflow-runner/src/main/java/.../factory/gate/GatePersistenceAndIntegration.java:38`

```java
if (flywayCommand.isBlank() && flywayRequired
        && Files.isDirectory(workspace.resolve("src/main/resources/db/migration"))) {
    flywayCommand = "mvn -q flyway:migrate -Dflyway.dryRunOutput";
}
```

**Problem:** fehlt das Verzeichnis, wird das Gate **übersprungen**. Eine fehlende
Migrationskonfiguration sieht aus wie „keine Migration nötig".

**Soll:** die Existenzprüfung entfernt und stattdessen die Policy befragen:

```java
boolean migrationExpected = persistingProject(workspace);   // z. B. JPA/JDBC im POM
if (flywayCommand.isBlank() && flywayRequired && migrationExpected) {
    flywayCommand = profile.commands().migration();         // Phase 3
}
if (flywayCommand.isBlank() && flywayRequired && migrationExpected) {
    diagnostics.add("persistence gate requires migration command but none configured");
    return GateSupport.fail(…, "FAIL_NO_MIGRATION_COMMAND", …);
}
```

**Achtung:** Diese Änderung macht das Gate für plain Java **strenger**. Sie
gehört deshalb zwingend mit `require_flyway: false` im plain-Java-Profil
zusammen ausgeliefert, sonst bricht jeder Nicht-DB-Service.

---

### Patch 1.4 — `GateSecuritySupplyChain`: Scan-Pfade aus dem Profil

**Datei:** `workflow-runner/src/main/java/.../factory/gate/GateSecuritySupplyChain.java:31`

```java
if (scanRoots.isEmpty()) scanRoots = List.of("src", ".", "pom.xml", "application.properties");
```

`pom.xml` ist Maven-spezifisch. Bei Gradle fehlt `build.gradle.kts` im Scan —
Build-Skripte sind aber ein häufiger Ort für eingebettete Zugangsdaten.

**Soll:** Default aus dem Profil (`build_files` + `secret_scan_defaults`), nicht
hartkodiert.

---

## 5. Phase 2 — `BuildToolDetector` (Deduplizierung)

Maven/Gradle-Erkennung existiert zweimal:

```
GateCompileAndUnit.java:33-35          → Befehl
TestIntegritySnapshot.java:223,247     → Build-Dateien parsen
```

Beide prüfen `pom.xml` / `build.gradle` / `build.gradle.kts` unabhängig. Bei
Änderungen driften sie auseinander.

### 5.1 Neue Klasse

**Datei:** `workflow-runner/src/main/java/.../factory/buildtool/BuildToolDetector.java`

```java
package de.augmentia.qoc.workflowrunner.factory.buildtool;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Erkennt das Build-Tool eines Workspaces aus den vorhandenen Build-Dateien.
 *
 * <p>Die Erkennung ist absichtlich dateibasiert und kennt keine
 * Tool-spezifischen Kommandos — die kommen aus dem Technologie-Profil
 * ({@code factory-policy.yaml: technology}).</p>
 */
public final class BuildToolDetector {

    /** Erkanntes Build-Tool. */
    public enum Kind { MAVEN, GRADLE, UNKNOWN }

    /**
     * @param kind          erkanntes Tool
     * @param buildFile     Pfad relativ zum Workspace, oder {@code ""}
     * @param wrapper       {@code true} wenn ein Wrapper vorhanden ist
     */
    public record Result(Kind kind, String buildFile, boolean wrapper) {}

    private static final List<String> MAVEN_FILES = List.of("pom.xml");
    private static final List<String> GRADLE_FILES =
            List.of("build.gradle.kts", "build.gradle");

    private BuildToolDetector() {}

    /**
     * Erkennt das Build-Tool. Bei mehreren Treffern gewinnt die Reihenfolge
     * in {@link #GRADLE_FILES} bzw. {@link #MAVEN_FILES}; Maven hat Vorrang,
     * weil ein Hybrid-Projekt mit {@code pom.xml} historisch Maven ist.
     */
    public static Result detect(Path workspace) {
        if (workspace == null) return new Result(Kind.UNKNOWN, "", false);
        Path root = workspace.toAbsolutePath().normalize();
        for (String name : MAVEN_FILES) {
            if (Files.isRegularFile(root.resolve(name))) {
                return new Result(Kind.MAVEN, name,
                        Files.isRegularFile(root.resolve("mvnw")));
            }
        }
        for (String name : GRADLE_FILES) {
            if (Files.isRegularFile(root.resolve(name))) {
                return new Result(Kind.GRADLE, name,
                        Files.isRegularFile(root.resolve("gradlew")));
            }
        }
        return new Result(Kind.UNKNOWN, "", false);
    }
}
```

### 5.2 Verbraucher umstellen

**`GateCompileAndUnit.java:31-42`:**

```java
String command = GateOptions.string(opts, "command", "build_command", "buildCommand");
if (command.isBlank()) {
    BuildToolDetector.Result build = BuildToolDetector.detect(workspace);
    command = switch (build.kind()) {
        case MAVEN  -> "mvn test";
        case GRADLE -> build.wrapper() ? "./gradlew test" : "gradle test";
        case UNKNOWN -> "";
    };
}
```

Der Wrapper wird damit erstmals berücksichtigt — heute ruft das Gate `gradle`
statt `./gradlew` auf, was in Umgebungen ohne globales Gradle scheitert.

**`TestIntegritySnapshot.java:218`:** nur den Zweig des erkannten Tools
ausführen, nicht beide.

---

## 6. Phase 3 — Technologie-Profil (strukturelle Lösung)

Statt Technologie über zehn verstreute `mcpArgs` zu verteilen: **ein
Profil-Begriff**.

### 6.1 Schema erweitern

**Datei:** `factory-policy.yaml` — neuer Abschnitt `technology`:

```yaml
technology:
  name: "spring-boot-java"
  build_tool: "maven"                  # maven | gradle
  build_files: ["pom.xml"]
  test_source_sets: ["src/test"]
  main_source_set: "src/main/java"
  lang_version: "21"
  archunit_test: "ArchitectureTest"
  secret_scan_paths: ["src", "pom.xml", "application.properties"]
  commands:
    test: "mvn test"
    archunit: "mvn -q test -Dtest=ArchitectureTest"
    migration: "mvn -q flyway:migrate -Dflyway.dryRunOutput"
  gates:
    require_flyway: false
    run_archunit: false
  template_id: "spring-boot-service"
  prompt_constraints: |
    This project uses Spring Boot, JPA, Flyway and Kafka.
    Follow the existing package layout.
```

Für plain Java:

```yaml
technology:
  name: "plain-java-gradle"
  build_tool: "gradle"
  build_files: ["build.gradle.kts", "settings.gradle.kts", "gradle/wrapper/**"]
  test_source_sets: ["src/test/java"]
  main_source_set: "src/main/java"
  lang_version: "21"
  archunit_test: "ArchitectureTest"
  secret_scan_paths: ["src", "build.gradle.kts"]
  commands:
    test: "./gradlew test"
    archunit: "./gradlew test --tests '*ArchitectureTest'"
    migration: ""
  gates:
    require_flyway: false
    run_archunit: true
  template_id: "plain-java-service"
  prompt_constraints: |
    This project is plain Java. Do not introduce Spring, JPA, Kafka, Flyway
    or any application framework. Use only the JDK and the declared libraries.
```

### 6.2 Java-Record ergänzen

**Datei:** `FactoryPolicy.java` — Record-Komponente `Technology`:

```java
public record Technology(
        String name, String buildTool, List<String> buildFiles,
        List<String> testSourceSets, String mainSourceSet, String langVersion,
        String archunitTest, List<String> secretScanPaths,
        Commands commands, GateToggles gates,
        String templateId, String promptConstraints) {

    public record Commands(String test, String archunit, String migration) {}
    public record GateToggles(boolean requireFlyway, boolean runArchunit) {}
}
```

`parse(root)` um den Abschnitt erweitern, `defaults()` mit den heutigen
Spring-Boot-Werten füllen — dann bleibt das Bestandsverhalten identisch.

### 6.3 Verbraucher

| Verbraucher | liest |
|---|---|
| `GateCompileAndUnit` | `commands.test` |
| `GatePersistenceAndIntegration` | `commands.migration`, `gates.requireFlyway` |
| `GateArchitectureAndQuality` | `commands.archunit`, `gates.runArchunit` |
| `GateSecuritySupplyChain` | `secretScanPaths` |
| `TestIntegritySnapshot` | `testSourceSets`, `buildFiles` |
| `Scaffolder`-Aufruf | `templateId` als Default für `template_id` |
| Agent-Node | `promptConstraints` als Zusatz im System-Prompt |

### 6.4 Mehrere Profile

Profile als eigene Dateien, damit ein Kunde mehrere Plattformen fahren kann:

```
factory/config/profiles/
├── spring-boot-java.yaml
├── plain-java-gradle.yaml
└── quarkus-java.yaml
```

`FactoryPolicy.load(data, profileName)` liest
`profiles/<profileName>.yaml`; fehlt sie, greift der Abschnitt in
`factory-policy.yaml`.

---

## 7. Phase 4 — Optionen an Subworkflows durchreichen

**Die eine Änderung, die Phase 1–3 erst wirksam macht.**

### 7.1 Ist

`DefaultNodeDispatcher.java:416-421`:

```java
WorkflowExecutor executor = new WorkflowExecutor(engine, store, mcpManager, agentStore);
WorkflowExecution execution = executor.executeRun(
        expanded, input == null ? "" : input, principal);
```

Kein Weg, dem Subworkflow Optionen mitzugeben. `n_verify` kann
`gate2`/`gate3`/`gate5` nicht konfigurieren.

### 7.2 Soll

```java
// 1) Optionen des aufrufenden Nodes sammeln
Map<String, Object> opts = mcpArgs(node);            // node.data().mcpArgs()

// 2) Subworkflow-Kontext mit Overrides starten
WorkflowExecution execution = executor.executeRun(
        expanded, input == null ? "" : input, principal,
        WorkflowContext.defaultsWithOverrides(opts)); // 3) Overrides im Kontext
```

### 7.3 Override-Auflösung

`GateOptions.from(node, input)` bekommt eine dritte Quelle:

```
Priorität (hoch → niedrig):
  1. node.data().mcpArgs()            (spezifischster Ort)
  2. ctx.getState("_mcpOverrides")    (vom Eltern-Workflow durchgereicht)
  3. input-JSON                       (Laufzeitdaten)
```

Damit kann `n_verify.mcpArgs = { "profile": "plain-java-gradle" }` die gesamte
Kaskade umstellen, ohne `sub_verification_cascade.json` anzufassen.

### 7.4 Risiko

`WorkflowContext` ist journal-relevant (`restore(...)`). Der neue State-Key
`_mcpOverrides` muss:

- mit `_`-Präfix beginnen (wird von `ContextAssembler.appendFull` gefiltert,
  landet also nicht im LLM-Kontext),
- im Journal persistiert werden, damit ein Resume dieselben Overrides sieht,
- bei verschachtelten Subworkflows additiv sein (Kind gewinnt).

---

## 8. Phase 5 — Templates entkoppeln

### 8.1 Template-eigene Variablen

`Scaffolder.variables()` (Zeile 172-208) hartkodiert vier Versionen. Statt
dessen: eine Datei **im Template**.

```
factory/config/templates/plain-java-service/template.properties
```

```properties
java_version=21
archunit_version=1.3.0
```

`Scaffolder.loadExternalTemplates` liest sie (neben `template.index`, das bereits
übersprungen wird, Zeile 316) und merged sie **unter** die übergebenen
`bom_versions` — Template-Defaults sind schwächer als der Aufruf.

**Gewinn:** ein neues Template ist vollständig autark; der Java-Code braucht
keine Quarkus-Konstante mehr zu kennen.

### 8.2 Einheitliches Template-Layout

```
templates/<id>/
├── template.properties        # Versionen, Defaults
├── template.meta.yaml         # Plattform-Metadaten (optional, Phase 3)
├── README.md.tmpl
├── pom.xml.tmpl | build.gradle.kts.tmpl
└── src/
    ├── main/java/{{basePackagePath}}/…
    └── test/java/{{basePackagePath}}/ArchitectureTest.java.tmpl
```

### 8.3 `hasDirectFiles`-Falle entfernen

`Scaffolder.loadExternalTemplates:307`:

```java
} else if (hasDirectFiles(root)) {
    templateDir = root;
}
```

Existiert `<root>/<template_id>` nicht, wird der **ganze Root** flach gerendert.
Empirisch geprüft: `template_id="does-not-exist"` erzeugte
`maven-pom` + `spring-boot-service/**` (6 Dateien) statt eines Fehlers.

**Soll:** `hasDirectFiles` streichen und `TEMPLATE_NOT_FOUND` zurückgeben.
Danach kann `maven-pom.mustache` im Root gelöscht werden (toter Ballast).

---

## 9. Phase 6 — Agent-Prompts technologiefrei machen

Die Prompts sind bereits **Konfiguration** (`factory/config/agents/*.json`), aber
inhaltlich plattformgebunden:

| Agent | Technologiespezifisch |
|---|---|
| `agent_contract_designer` | „Flyway" 2×, „Kafka" 3×, „Avro" 1× |
| `agent_domain_builder` | „pom.xml" 2× („Do NOT explore … pom.xml") |
| `agent_test_writer` | „Flyway" 1×, „Kafka" 1× |

### 9.1 Prompt-Aufbau

```
systemPrompt = <technologiefreier Kern>
             + "\n\n" + technology.prompt_constraints
```

Der Kern bleibt in `agent_*.json`. Die Plattform-Zeilen kommen aus dem Profil
(Phase 3, `promptConstraints`). `DefaultNodeDispatcher.resolveSystemPrompt`
(Zeile 1755) hängt sie an — an derselben Stelle, an der heute
`def.systemPrompt()` mit `agentDef.systemPrompt()` kombiniert wird.

> **Achtung, Semantik:** `resolveSystemPrompt` gibt **entweder** den
> Workflow-Prompt **oder** den Agent-Prompt zurück, nicht beide. Ein
> `promptConstraints`-Zusatz muss deshalb am Rückgabewert angehängt werden,
> nicht als dritte Quelle eingefügt — sonst überschreibt der Workflow-Prompt
> weiterhin alles (`wf_greenfield_01_14.json` setzt `systemPrompt` auf
> Workflow-Ebene, siehe Zeile 7 der Datei).

### 9.2 Konkrete Umformulierungen

| heute | technologiefrei |
|---|---|
| „Do NOT explore the workspace, pom.xml, or source tree." | „Do NOT explore the workspace, the build file, or the source tree." |
| „Create the Flyway migration for the new table." | „Create the schema migration artifact declared by the technology profile." |
| „Publish the event to Kafka with DLQ." | „Publish the event on the messaging transport declared by the profile." |

### 9.3 Grenze

`agent_contract_designer` hat ein `responseSchema` mit
`kind ∈ {OPENAPI, PROTOBUF, AVRO, JSON_SCHEMA, DB_MIGRATION, TRANSACTION_PLAN}`.
Das ist eine **technologiehaltige Enum**. Eine plain-Java-Anwendung ohne Kafka
wird nie `AVRO` liefern — das Schema ist aber nicht schädlich, nur unnötig
breit. Umbau erst, wenn ein Profil tatsächlich andere Artefakt-Kinds braucht.

---

## 10. Abhängigkeiten der Phasen

```
Phase 0  (Konfiguration)        ─── unabhängig, sofort
   │
Phase 1  (Policy binden)        ─── unabhängig, 4 Patches
   │
Phase 2  (BuildToolDetector)    ─── braucht Phase 1.2 (Snapshot-Umbau)
   │
Phase 3  (Technologie-Profil)   ─── braucht Phase 2 (detect → profile)
   │
Phase 4  (Subworkflow-Options)  ─── braucht Phase 3 (sonst kein Profil zum Durchreichen)
   │
Phase 5  (Templates)            ─── parallel zu 1–4 möglich
   │
Phase 6  (Prompts)              ─── braucht Phase 3 (promptConstraints)
```

**Kritischer Pfad:** 1.1 → 2 → 3 → 4. Phase 5 und 6 sind unabhängig.

---

## 11. Akzeptanzkriterien

Nach **Phase 1**:

- [ ] `build.gradle`-Änderung durch einen Agenten wird mit
      `PATH_POLICY_VIOLATION` abgelehnt, wenn sie in
      `protected_build_paths` steht
- [ ] `PatchApplierGuardTest` deckt Maven **und** Gradle ab
- [ ] Ohne `factory-policy.yaml` verhält sich alles wie vorher
      (`FactoryPolicy.defaults()`)

Nach **Phase 2**:

- [ ] `BuildToolDetector` hat Tests für: nur `pom.xml`, nur
      `build.gradle.kts`, beide, keins, Wrapper vorhanden/fehlend
- [ ] `GateCompileAndUnit` ruft bei Gradle-Wrapper `./gradlew test`
- [ ] `TestIntegritySnapshot` parst bei beiden Build-Dateien nur die erkannte
- [ ] Keine Duplikation der Dateinamen-Listen mehr im Code

Nach **Phase 3**:

- [ ] `technology`-Abschnitt wird von allen fünf Gates gelesen
- [ ] Ein Workspace ohne `pom.xml` und ohne `build.gradle` liefert
      `UNKNOWN` und ein Gate-Diagnose, keinen stillen Erfolg
- [ ] Zwei Profile gleichzeitig ladbar, Auswahl über `profile`-Key

Nach **Phase 4**:

- [ ] `n_verify.mcpArgs.profile` stellt alle sechs Gates der Kaskade um
- [ ] `_mcpOverrides` erscheint nicht im LLM-Kontext
      (`ContextAssembler.appendFull` filtert `_`-Präfixe)
- [ ] Resume nach Crash sieht dieselben Overrides (Journal-Roundtrip-Test)

Nach **Phase 5**:

- [ ] `template_id="does-not-exist"` liefert `TEMPLATE_NOT_FOUND`
      statt 6 gerenderter Dateien
- [ ] `maven-pom.mustache` ist gelöscht
- [ ] Ein Template bringt seine Versionen selbst mit

Nach **Phase 6**:

- [ ] Kein `agent_*.json` enthält noch `pom.xml`, `Flyway`, `Kafka` im
      technologiefreien Kern
- [ ] `promptConstraints` erscheint im gerenderten System-Prompt

---

## 12. Was ausdrücklich **nicht** geändert wird

| Bereich | Grund |
|---|---|
| `ProviderAdapter` | bereits sauber; langchain4j nur in `quarkus/` |
| `TemplateResolver` | löst `${node.output.x}` — technologieunabhängig |
| `ConditionEvaluator` | kennt nur Strings, Zahlen, State — technologieunabhängig |
| `GraphCompiler` | Node-Typen sind bereits registry-getrieben |
| `WorkflowDefinition` | reines Datenmodell |
| Die 6-Phasen-Struktur | fachlich, nicht technisch |

---

## 13. Offene Punkte

1. **Wo lebt `technology`?** In `factory-policy.yaml` (ein Profil) oder in
   `profiles/*.yaml` (mehrere)? Empfehlung: beides — `factory-policy.yaml` ist
   der Default, `profiles/` überschreibt.
2. **Wer wählt das Profil?** `n_scaffold.mcpArgs.template_id` ist heute der
   einzige Plattform-Zeiger. Sauberer wäre ein `profile`-Key auf Workflow-Ebene
   (`def.mcpArgs`), damit alle Nodes dasselbe Profil sehen.
3. **`langchain4j` wirklich raus?** Nur wenn `quarkus/` gegen einen anderen
   Adapter getauscht wird. Heute ist es eine von mehreren möglichen
   Implementierungen — kein Technologie-Zwang.
4. **Gradle-Wrapper-Ausführbarkeit.** `ProcessRunner.run(workspace, command, …)`
   führt über die Shell; `./gradlew` braucht das Executable-Bit. In Containern
   mit Windows-Mounts fehlt es häufig. `BuildToolDetector.wrapper()` macht das
   sichtbar, löst es aber nicht.

---

## 14. Kurzfassung für Eilige

1. **Sofort ohne Code:** `template_id` tauschen, `command`/`flyway_command`/
   `require_flyway` per `mcpArgs` setzen. Reicht für einen Wechsel.
2. **Erster echter Fehler:** `PatchApplier` ignoriert
   `protected_build_paths` → Gradle-Build-Dateien sind ungeschützt.
3. **Größte strukturelle Lücke:** `handleSubworkflow` reicht keine Optionen
   durch → die 6-Stufen-Kaskade ist nur durch Editieren der Subworkflow-Datei
   konfigurierbar.
4. **Der Umbau in vier Schritten:** Policy binden → `BuildToolDetector` →
   Technologie-Profil → Options-Durchreichung.
5. **Unvermeidbare Grenze:** ohne neues Template gibt es keinen
   Technologiewechsel — die ArchUnit-Testdatei ist plattformspezifisch und
   bricht sonst das Compile-Gate.
