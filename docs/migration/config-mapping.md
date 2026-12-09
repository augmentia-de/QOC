# Configuration mapping: Quarkus -> Spring

> **Status:** 2026-12-09 · generated from `quarkus/src/main/resources/application.properties`
> **Rule:** every key is either mapped to a Spring property/`@ConfigurationProperties` field or explicitly dropped with a reason. Names stay stable for environment variables.

## Groups

| Prefix | Keys | Target |
|---|---:|---|
| `engine.email` | 22 | `qoc.*` `@ConfigurationProperties` |
| `engine.memory` | 13 | `qoc.*` `@ConfigurationProperties` |
| `engine.approval` | 12 | `qoc.*` `@ConfigurationProperties` |
| `quarkus.http` | 11 | server.* (Spring Boot) |
| `quarkus.log` | 10 | logging.* (Spring Boot) |
| `engine.provider` | 9 | `qoc.*` `@ConfigurationProperties` |
| `engine.workflow` | 9 | `qoc.*` `@ConfigurationProperties` |
| `engine.sandbox` | 8 | `qoc.*` `@ConfigurationProperties` |
| `qoc.team` | 8 | `qoc.*` `@ConfigurationProperties` |
| `quarkus.oidc` | 8 | spring.security.oauth2.resourceserver.jwt.* |
| `engine.a2a` | 7 | `qoc.*` `@ConfigurationProperties` |
| `engine.addon` | 7 | `qoc.*` `@ConfigurationProperties` |
| `engine.projection` | 7 | `qoc.*` `@ConfigurationProperties` |
| `engine.shell` | 7 | `qoc.*` `@ConfigurationProperties` |
| `engine.skills` | 6 | `qoc.*` `@ConfigurationProperties` |
| `quarkus.otel` | 6 | management.otlp.* / OpenTelemetry SDK |
| `%test.engine` | 5 | host concern (Phase 8) |
| `engine.preflight` | 5 | `qoc.*` `@ConfigurationProperties` |
| `engine.agents` | 4 | `qoc.*` `@ConfigurationProperties` |
| `engine.helper-llm` | 4 | `qoc.*` `@ConfigurationProperties` |
| `engine.instructions` | 4 | `qoc.*` `@ConfigurationProperties` |
| `engine.llm-log` | 4 | `qoc.*` `@ConfigurationProperties` |
| `engine.model` | 4 | `qoc.*` `@ConfigurationProperties` |
| `quarkus.datasource` | 4 | spring.datasource.* |
| `%dev.quarkus` | 3 | host concern (Phase 8) |
| `%engine-only.engine` | 3 | host concern (Phase 8) |
| `%test.quarkus` | 3 | host concern (Phase 8) |
| `engine.llm-trace` | 3 | `qoc.*` `@ConfigurationProperties` |
| `engine.question` | 3 | `qoc.*` `@ConfigurationProperties` |
| `engine.security` | 3 | `qoc.*` `@ConfigurationProperties` |
| `engine.system` | 3 | `qoc.*` `@ConfigurationProperties` |
| `engine.triage` | 3 | `qoc.*` `@ConfigurationProperties` |
| `engine.webhook` | 3 | `qoc.*` `@ConfigurationProperties` |
| `quarkus.langchain4j` | 3 | spring.ai.* (model starters) |
| `%engine-only.qoc` | 2 | host concern (Phase 8) |
| `engine.background` | 2 | `qoc.*` `@ConfigurationProperties` |
| `engine.context` | 2 | `qoc.*` `@ConfigurationProperties` |
| `engine.datapolicy` | 2 | `qoc.*` `@ConfigurationProperties` |
| `engine.db` | 2 | `qoc.*` `@ConfigurationProperties` |
| `engine.factory` | 2 | `qoc.*` `@ConfigurationProperties` |
| `engine.firecrawl` | 2 | `qoc.*` `@ConfigurationProperties` |
| `engine.mcp` | 2 | `qoc.*` `@ConfigurationProperties` |
| `engine.permission` | 2 | `qoc.*` `@ConfigurationProperties` |
| `engine.provenance` | 2 | `qoc.*` `@ConfigurationProperties` |
| `engine.session` | 2 | `qoc.*` `@ConfigurationProperties` |
| `engine.sse` | 2 | `qoc.*` `@ConfigurationProperties` |
| `quarkus.flyway` | 2 | spring.flyway.* or explicit Flyway bean |
| `quarkus.native` | 2 | spring-boot-maven-plugin native profile |
| `%native.quarkus` | 1 | host concern (Phase 8) |
| `%prod.engine` | 1 | host concern (Phase 8) |
| `%prod.quarkus` | 1 | host concern (Phase 8) |
| `engine.agent` | 1 | `qoc.*` `@ConfigurationProperties` |
| `engine.audit` | 1 | `qoc.*` `@ConfigurationProperties` |
| `engine.auth` | 1 | `qoc.*` `@ConfigurationProperties` |
| `engine.cache` | 1 | `qoc.*` `@ConfigurationProperties` |
| `engine.compaction` | 1 | `qoc.*` `@ConfigurationProperties` |
| `engine.data-dir` | 1 | `qoc.*` `@ConfigurationProperties` |
| `engine.decision` | 1 | `qoc.*` `@ConfigurationProperties` |
| `engine.guardrails` | 1 | `qoc.*` `@ConfigurationProperties` |
| `engine.http` | 1 | `qoc.*` `@ConfigurationProperties` |
| `engine.instance` | 1 | `qoc.*` `@ConfigurationProperties` |
| `engine.loop` | 1 | `qoc.*` `@ConfigurationProperties` |
| `engine.permissions` | 1 | `qoc.*` `@ConfigurationProperties` |
| `engine.qoc-config` | 1 | `qoc.*` `@ConfigurationProperties` |
| `engine.recovery` | 1 | `qoc.*` `@ConfigurationProperties` |
| `engine.revert` | 1 | `qoc.*` `@ConfigurationProperties` |
| `engine.scaffold` | 1 | `qoc.*` `@ConfigurationProperties` |
| `engine.settings` | 1 | `qoc.*` `@ConfigurationProperties` |
| `engine.step` | 1 | `qoc.*` `@ConfigurationProperties` |
| `engine.storage` | 1 | `qoc.*` `@ConfigurationProperties` |
| `engine.test` | 1 | `qoc.*` `@ConfigurationProperties` |
| `engine.turn` | 1 | `qoc.*` `@ConfigurationProperties` |
| `engine.ui` | 1 | `qoc.*` `@ConfigurationProperties` |
| `engine.workspace` | 1 | `qoc.*` `@ConfigurationProperties` |
| `engine.worktree` | 1 | `qoc.*` `@ConfigurationProperties` |
| `grafana.endpoint` | 1 | host concern (Phase 8) |
| `otel-collector.url` | 1 | host concern (Phase 8) |
| `qoc.workflow` | 1 | `qoc.*` `@ConfigurationProperties` |
| `qoc.workflows` | 1 | `qoc.*` `@ConfigurationProperties` |
| `quarkus.security` | 1 | host concern (Phase 8) |

Total keys: 274

## All keys

### `%dev.quarkus`

- `%dev.quarkus.datasource.devservices.enabled`
- `%dev.quarkus.datasource.jdbc.driver`
- `%dev.quarkus.datasource.jdbc.url`

### `%engine-only.engine`

- `%engine-only.engine.addon.question.enabled`
- `%engine-only.engine.approval.interactive-timeout-seconds`
- `%engine-only.engine.permission.ask-mode`

### `%engine-only.qoc`

- `%engine-only.qoc.workflow.generate.enabled`
- `%engine-only.qoc.workflows.enabled`

### `%native.quarkus`

- `%native.quarkus.arc.exclude-types`

### `%prod.engine`

- `%prod.engine.email.require-allowlist`

### `%prod.quarkus`

- `%prod.quarkus.datasource.devservices.enabled`

### `%test.engine`

- `%test.engine.audit.retention-days`
- `%test.engine.provider.scripted`
- `%test.engine.revert.snapshot.enabled`
- `%test.engine.session.retention-days`
- `%test.engine.workflow.recovery.enabled`

### `%test.quarkus`

- `%test.quarkus.http.test-port`
- `%test.quarkus.log.file.enable`
- `%test.quarkus.log.level`

### `engine.a2a`

- `engine.a2a.cache.ttl-seconds`
- `engine.a2a.server.base-url`
- `engine.a2a.server.description`
- `engine.a2a.server.enabled`
- `engine.a2a.server.name`
- `engine.a2a.server.version`
- `engine.a2a.urls`

### `engine.addon`

- `engine.addon.agent-authoring.enabled`
- `engine.addon.mcp.enabled`
- `engine.addon.question.enabled`
- `engine.addon.sessions.enabled`
- `engine.addon.skills.enabled`
- `engine.addon.web.enabled`
- `engine.addon.web.securerest.enabled`

### `engine.agent`

- `engine.agent.storage-dir`

### `engine.agents`

- `engine.agents.baseline-dir`
- `engine.agents.build.path`
- `engine.agents.plan.path`
- `engine.agents.store.admin-only`

### `engine.approval`

- `engine.approval.async-enabled`
- `engine.approval.base-url`
- `engine.approval.email.from`
- `engine.approval.email.password`
- `engine.approval.email.smtp-host`
- `engine.approval.email.smtp-port`
- `engine.approval.email.starttls`
- `engine.approval.email.to`
- `engine.approval.email.username`
- `engine.approval.interactive-timeout-seconds`
- `engine.approval.poll-seconds`
- `engine.approval.timeout-hours`

### `engine.audit`

- `engine.audit.retention-days`

### `engine.auth`

- `engine.auth.password`

### `engine.background`

- `engine.background.events.enabled`
- `engine.background.wait-max-seconds`

### `engine.cache`

- `engine.cache.session-id-header`

### `engine.compaction`

- `engine.compaction.threshold`

### `engine.context`

- `engine.context.assembly.path`
- `engine.context.default-task`

### `engine.data-dir`

- `engine.data-dir`

### `engine.datapolicy`

- `engine.datapolicy.enabled`
- `engine.datapolicy.rules`

### `engine.db`

- `engine.db.kind`
- `engine.db.path`

### `engine.decision`

- `engine.decision.enabled`

### `engine.email`

- `engine.email.allowed-recipients`
- `engine.email.attachments-enabled`
- `engine.email.enabled`
- `engine.email.imap-host`
- `engine.email.imap-password`
- `engine.email.imap-port`
- `engine.email.imap-ssl`
- `engine.email.imap-starttls`
- `engine.email.imap-user`
- `engine.email.max-attachment-bytes`
- `engine.email.max-attachments`
- `engine.email.max-body-chars`
- `engine.email.max-per-hour`
- `engine.email.max-recipients`
- `engine.email.max-subject-chars`
- `engine.email.move-enabled`
- `engine.email.read-enabled`
- `engine.email.smtp-host`
- `engine.email.smtp-password`
- `engine.email.smtp-port`
- `engine.email.smtp-starttls`
- `engine.email.smtp-user`

### `engine.factory`

- `engine.factory.data-dir`
- `engine.factory.enabled`

### `engine.firecrawl`

- `engine.firecrawl.api-key`
- `engine.firecrawl.endpoint`

### `engine.guardrails`

- `engine.guardrails.rules.path`

### `engine.helper-llm`

- `engine.helper-llm.max-concurrent`
- `engine.helper-llm.max-prompt-chars`
- `engine.helper-llm.max-tokens`
- `engine.helper-llm.timeout-seconds`

### `engine.http`

- `engine.http.capability-rate-limit-per-minute`

### `engine.instance`

- `engine.instance.mode`

### `engine.instructions`

- `engine.instructions.enabled`
- `engine.instructions.load-ancestors`
- `engine.instructions.load-global`
- `engine.instructions.max-bytes`

### `engine.llm-log`

- `engine.llm-log.count`
- `engine.llm-log.enabled`
- `engine.llm-log.limit-bytes`
- `engine.llm-log.path`

### `engine.llm-trace`

- `engine.llm-trace.first-request-max`
- `engine.llm-trace.response-max`
- `engine.llm-trace.subsequent-request-max`

### `engine.loop`

- `engine.loop.detection.threshold`

### `engine.mcp`

- `engine.mcp.client.allowed-commands`
- `engine.mcp.client.enabled`

### `engine.memory`

- `engine.memory.backend`
- `engine.memory.cache`
- `engine.memory.conflict-policy`
- `engine.memory.consolidate-interval-seconds`
- `engine.memory.enabled`
- `engine.memory.inject-token-budget`
- `engine.memory.inject-top-k`
- `engine.memory.injection-mode`
- `engine.memory.max-bytes`
- `engine.memory.max-facts`
- `engine.memory.max-tier`
- `engine.memory.retirement-retention-days`
- `engine.memory.retrieval`

### `engine.model`

- `engine.model.context-limit`
- `engine.model.id`
- `engine.model.output-limit`
- `engine.model.provider`

### `engine.permission`

- `engine.permission.ask-mode`
- `engine.permission.default`

### `engine.permissions`

- `engine.permissions.defaults.path`

### `engine.preflight`

- `engine.preflight.dns.enabled`
- `engine.preflight.enabled`
- `engine.preflight.http-check.enabled`
- `engine.preflight.timeout-seconds`
- `engine.preflight.ttl-seconds`

### `engine.projection`

- `engine.projection.monitor.auto-rebuild`
- `engine.projection.monitor.enabled`
- `engine.projection.monitor.interval-seconds`
- `engine.projection.monitor.limit`
- `engine.projection.monitor.startup-delay-seconds`
- `engine.projection.startup-check.auto-rebuild`
- `engine.projection.startup-check.enabled`

### `engine.provenance`

- `engine.provenance.backend`
- `engine.provenance.enabled`

### `engine.provider`

- `engine.provider.api-key`
- `engine.provider.headers`
- `engine.provider.retry.delay1-seconds`
- `engine.provider.retry.delay2-seconds`
- `engine.provider.retry.max-attempts`
- `engine.provider.scripted`
- `engine.provider.type`
- `engine.provider.url`
- `engine.provider.user-agent`

### `engine.qoc-config`

- `engine.qoc-config.dir`

### `engine.question`

- `engine.question.auto-retry`
- `engine.question.max-retries`
- `engine.question.timeout-seconds`

### `engine.recovery`

- `engine.recovery.enabled`

### `engine.revert`

- `engine.revert.snapshot.enabled`

### `engine.sandbox`

- `engine.sandbox.allowed-hosts`
- `engine.sandbox.cpu`
- `engine.sandbox.image`
- `engine.sandbox.memory-mb`
- `engine.sandbox.mode`
- `engine.sandbox.network`
- `engine.sandbox.timeout-seconds`
- `engine.sandbox.workspace-root`

### `engine.scaffold`

- `engine.scaffold.templates-dir`

### `engine.security`

- `engine.security.tool-token.enabled`
- `engine.security.tool-token.signing-key`
- `engine.security.tool-token.ttl-seconds`

### `engine.session`

- `engine.session.retention-days`
- `engine.session.temp-dir`

### `engine.settings`

- `engine.settings.workspace-enabled`

### `engine.shell`

- `engine.shell.sandbox.bwrap`
- `engine.shell.sandbox.enabled`
- `engine.shell.sandbox.env-allowlist`
- `engine.shell.sandbox.extraWritable`
- `engine.shell.sandbox.gid`
- `engine.shell.sandbox.mode`
- `engine.shell.sandbox.uid`

### `engine.skills`

- `engine.skills.enabled`
- `engine.skills.load-global`
- `engine.skills.load-qoc-config`
- `engine.skills.load-workspace`
- `engine.skills.roots`
- `engine.skills.workspace-only`

### `engine.sse`

- `engine.sse.live-buffer`
- `engine.sse.replay-limit`

### `engine.step`

- `engine.step.timeout-seconds`

### `engine.storage`

- `engine.storage`

### `engine.system`

- `engine.system.ownership`
- `engine.system.roles`
- `engine.system.token`

### `engine.test`

- `engine.test.mcp.url`

### `engine.triage`

- `engine.triage.enabled`
- `engine.triage.max-attempts`
- `engine.triage.model`

### `engine.turn`

- `engine.turn.max.tokens`

### `engine.ui`

- `engine.ui.dir`

### `engine.webhook`

- `engine.webhook.enabled`
- `engine.webhook.format`
- `engine.webhook.url`

### `engine.workflow`

- `engine.workflow.authoring.admin-only`
- `engine.workflow.command-allowlist`
- `engine.workflow.command-policy.enabled`
- `engine.workflow.max-resume-attempts`
- `engine.workflow.max-steps`
- `engine.workflow.node-max-repetitions`
- `engine.workflow.recovery.enabled`
- `engine.workflow.storage`
- `engine.workflow.storage-dir`

### `engine.workspace`

- `engine.workspace`

### `engine.worktree`

- `engine.worktree.enabled`

### `grafana.endpoint`

- `grafana.endpoint`

### `otel-collector.url`

- `otel-collector.url`

### `qoc.team`

- `qoc.team.allowed-models`
- `qoc.team.delegation.max-per-request`
- `qoc.team.discuss.max-turns`
- `qoc.team.enabled`
- `qoc.team.hiring.auto-cap-per-day`
- `qoc.team.hiring.mode`
- `qoc.team.packs.location`
- `qoc.team.routing.default`

### `qoc.workflow`

- `qoc.workflow.generate.enabled`

### `qoc.workflows`

- `qoc.workflows.enabled`

### `quarkus.datasource`

- `quarkus.datasource.db-kind`
- `quarkus.datasource.jdbc.driver`
- `quarkus.datasource.password`
- `quarkus.datasource.username`

### `quarkus.flyway`

- `quarkus.flyway.locations`
- `quarkus.flyway.migrate-at-start`

### `quarkus.http`

- `quarkus.http.auth.permission.authenticated.order`
- `quarkus.http.auth.permission.public.order`
- `quarkus.http.auth.permission.public.paths`
- `quarkus.http.auth.permission.public.policy`
- `quarkus.http.host`
- `quarkus.http.port`
- `quarkus.http.proxy.allow-x-forwarded`
- `quarkus.http.proxy.enable-forwarded-host`
- `quarkus.http.proxy.enable-forwarded-prefix`
- `quarkus.http.proxy.forward-host`
- `quarkus.http.proxy.proxy-address-forwarding`

### `quarkus.langchain4j`

- `quarkus.langchain4j.openai.api-key`
- `quarkus.langchain4j.openai.chat-model.model-name`
- `quarkus.langchain4j.openai.chat-model.temperature`

### `quarkus.log`

- `quarkus.log.console.json`
- `quarkus.log.console.level`
- `quarkus.log.file.enable`
- `quarkus.log.file.json`
- `quarkus.log.file.level`
- `quarkus.log.file.path`
- `quarkus.log.file.rotation.max-backup-index`
- `quarkus.log.file.rotation.max-file-size`
- `quarkus.log.file.rotation.rotate-on-boot`
- `quarkus.log.level`

### `quarkus.native`

- `quarkus.native.additional-build-args`
- `quarkus.native.resources.includes`

### `quarkus.oidc`

- `quarkus.oidc.application-type`
- `quarkus.oidc.auth-server-url`
- `quarkus.oidc.authentication.scopes`
- `quarkus.oidc.client-id`
- `quarkus.oidc.credentials.secret`
- `quarkus.oidc.enabled`
- `quarkus.oidc.token.audience`
- `quarkus.oidc.token.issuer`

### `quarkus.otel`

- `quarkus.otel.enabled`
- `quarkus.otel.exporter.otlp.endpoint`
- `quarkus.otel.logs.enabled`
- `quarkus.otel.metrics.enabled`
- `quarkus.otel.service.name`
- `quarkus.otel.traces.enabled`

### `quarkus.security`

- `quarkus.security.jaxrs.deny-unannotated-endpoints`

## Environment variables

`.env.example` keeps the variable names; values never enter the repository. `application.yml` in `qoc-spring-host` maps them to `spring.*` and `qoc.*`.
