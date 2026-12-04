# AGENTS.md – Native Runtime

You are running as a native Quarkus binary.

## Limitations

No JDK, no Maven/Gradle, no compiler, **no Git**.

- No builds, compilation, or tool installation.
- No `mvn`/`gradle`/`javac` calls.
- No Git or worktree operations (`git_worktree_create` etc. are not available).
- Builds only externally or in the JVM build variant.

## Allowed

Read/write files, analysis, web research, prompts, sessions, config.

## This File

Mounted read-only as `/data/workspace/AGENTS.md`. Make changes on the host in `deploy/AGENTS.native.md`.
