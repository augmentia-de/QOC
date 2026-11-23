package de.augmentia.qoc.workflowrunner.factory.delivery;

import de.augmentia.qoc.workflowrunner.factory.gate.GateOptions;
import de.augmentia.qoc.workflowrunner.factory.gate.ProcessRunner;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class PrCreator {

    private PrCreator() {}

    public record Result(String branch, String commitSha, String prUrl, List<String> diagnostics) {
        public Result {
            diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
        }
    }

    public static Result create(Path workspace, Map<String, Object> opts) {
        List<String> diagnostics = new ArrayList<>();
        String branch = GateOptions.string(opts, "branch", "branch_name", "branchName");
        if (branch.isBlank()) branch = "factory/run-" + System.currentTimeMillis();
        String baseBranch = GateOptions.string(opts, "base_branch", "baseBranch");
        if (baseBranch.isBlank()) baseBranch = "main";
        String commitMessage = GateOptions.string(opts, "commit_message", "commitMessage");
        if (commitMessage.isBlank()) commitMessage = "factory: automated change";
        String title = GateOptions.string(opts, "pr_title", "prTitle");
        if (title.isBlank()) title = "Factory automated change";
        String body = GateOptions.string(opts, "pr_body", "prBody");
        if (body.isBlank()) body = "Automated change created by qoc factory.";
        String token = GateOptions.string(opts, "github_token", "githubToken");
        if (token.isBlank()) token = System.getenv("GITHUB_TOKEN");
        if (token == null) token = "";
        String repo = GateOptions.string(opts, "github_repo", "githubRepo");
        if (repo.isBlank()) repo = System.getenv("GITHUB_REPOSITORY");
        if (repo == null) repo = "";

        // git branch + commit + push
        ProcessRunner.Result checkout = ProcessRunner.run(workspace, "git checkout -b " + branch, 60);
        if (checkout.exitCode() != 0 && !checkout.output().toLowerCase().contains("already exists")) {
            diagnostics.add("git checkout failed: " + GateOptions.tail(checkout.output(), 500));
            return new Result(branch, "", "", diagnostics);
        }
        ProcessRunner.Result add = ProcessRunner.run(workspace, "git add -A", 60);
        if (add.exitCode() != 0) {
            diagnostics.add("git add failed: " + GateOptions.tail(add.output(), 500));
            return new Result(branch, "", "", diagnostics);
        }
        ProcessRunner.Result commit = ProcessRunner.run(workspace, "git commit -m " + shellQuote(commitMessage), 120);
        if (commit.exitCode() != 0 && !commit.output().toLowerCase().contains("nothing to commit")) {
            diagnostics.add("git commit failed: " + GateOptions.tail(commit.output(), 500));
            return new Result(branch, "", "", diagnostics);
        }
        String commitSha = "";
        ProcessRunner.Result rev = ProcessRunner.run(workspace, "git rev-parse HEAD", 30);
        if (rev.exitCode() == 0) commitSha = rev.output().trim();

        ProcessRunner.Result push = ProcessRunner.run(workspace, "git push -u origin " + branch, 120);
        if (push.exitCode() != 0) {
            diagnostics.add("git push failed: " + GateOptions.tail(push.output(), 500));
            // continue; PR creation may still be attempted
        }

        String prUrl = "";
        if (!token.isBlank() && !repo.isBlank()) {
            try {
                HttpClient client = HttpClient.newHttpClient();
                String json = de.augmentia.qoc.workflowrunner.store.WorkflowJson.mapper().writeValueAsString(
                        Map.of("title", title, "body", body, "head", branch, "base", baseBranch));
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create("https://api.github.com/repos/" + repo + "/pulls"))
                        .header("Authorization", "Bearer " + token)
                        .header("Accept", "application/vnd.github+json")
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json))
                        .build();
                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() >= 200 && response.statusCode() < 300) {
                    Object parsed = de.augmentia.qoc.workflowrunner.store.WorkflowJson.mapper().readValue(response.body(), Object.class);
                    if (parsed instanceof Map<?, ?> m && m.get("html_url") != null) {
                        prUrl = String.valueOf(m.get("html_url"));
                    }
                } else {
                    diagnostics.add("github PR creation failed: HTTP " + response.statusCode());
                }
            } catch (Exception e) {
                diagnostics.add("github PR creation error: " + e.getMessage());
            }
        } else {
            diagnostics.add("github PR creation skipped (no token/repo)");
        }

        return new Result(branch, commitSha, prUrl, diagnostics);
    }

    private static String shellQuote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }
}

