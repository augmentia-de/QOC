import { describe, expect, test } from "bun:test";
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { loadConfig, parseArgs, resolveOptions } from "./args";

describe("parseArgs", () => {
  test("parses command and prompt", () => {
    const parsed = parseArgs(["run", "hello", "world"]);
    expect(parsed.command).toBe("run");
    expect(parsed.rest).toEqual(["hello", "world"]);
  });

  test("parses long and short options", () => {
    const parsed = parseArgs([
      "run", "-u", "http://example.test", "-t", "secret", "-a", "plan",
      "--format", "jsonl", "--thinking", "--tool-input", "--verbose",
      "--quiet", "--full", "--max-tool-output", "42", "hello",
    ]);
    expect(parsed.url).toBe("http://example.test");
    expect(parsed.token).toBe("secret");
    expect(parsed.agent).toBe("plan");
    expect(parsed.format).toBe("jsonl");
    expect(parsed.thinking).toBe(true);
    expect(parsed.toolInput).toBe(true);
    expect(parsed.verbose).toBe(true);
    expect(parsed.quiet).toBe(true);
    expect(parsed.full).toBe(true);
    expect(parsed.maxToolOutput).toBe(42);
    expect(parsed.rest).toEqual(["hello"]);
  });

  test("json is a format shortcut", () => {
    expect(parseArgs(["health", "--json"]).format).toBe("json");
  });

  test("rejects unknown options and invalid formats", () => {
    expect(() => parseArgs(["health", "--nope"])).toThrow();
    expect(() => parseArgs(["health", "--format", "xml"])).toThrow();
  });

  test("help and version short-circuit", () => {
    expect(parseArgs(["--help"]).command).toBe("help");
    expect(parseArgs(["--version"]).command).toBe("version");
  });
});

describe("resolveOptions", () => {
  test("flags beat environment and config", () => {
    const parsed = parseArgs(["run", "--url", "http://flag", "--format", "json", "hi"]);
    const options = resolveOptions(parsed, { url: "http://config", format: "text" },
      { QOC_URL: "http://env" }, false);
    expect(options.url).toBe("http://flag");
    expect(options.format).toBe("json");
  });

  test("environment beats config", () => {
    const parsed = parseArgs(["health"]);
    const options = resolveOptions(parsed, { url: "http://config", agent: "plan" },
      { QOC_URL: "http://env", QOC_FORMAT: "jsonl" }, false);
    expect(options.url).toBe("http://env");
    expect(options.format).toBe("jsonl");
  });

  test("auto resolves to pretty on tty and plain otherwise", () => {
    const parsed = parseArgs(["health"]);
    expect(resolveOptions(parsed, {}, {}, true).format).toBe("pretty");
    expect(resolveOptions(parsed, {}, {}, false).format).toBe("plain");
  });

  test("NO_COLOR disables color", () => {
    const parsed = parseArgs(["health", "--color", "always"]);
    const options = resolveOptions(parsed, {}, { NO_COLOR: "1" }, true);
    expect(options.color).toBe(false);
  });

  test("defaults are applied", () => {
    const options = resolveOptions(parseArgs(["run", "hi"]), {}, {}, false);
    expect(options.url).toBe("http://localhost:8080");
    expect(options.format).toBe("plain");
    expect(options.agent).toBe("build");
    expect(options.maxToolOutput).toBe(300);
  });

  test("loads config from XDG_CONFIG_HOME", () => {
    const dir = mkdtempSync(join(tmpdir(), "qoc-tui-config-"));
    try {
      mkdirSync(join(dir, "qoc"), { recursive: true });
      writeFileSync(join(dir, "qoc", "tui.json"),
        JSON.stringify({ url: "http://config", format: "jsonl", thinking: true }));
      const config = loadConfig({ XDG_CONFIG_HOME: dir });
      expect(config.url).toBe("http://config");
      expect(config.format).toBe("jsonl");
      expect(config.thinking).toBe(true);
    } finally {
      rmSync(dir, { recursive: true, force: true });
    }
  });
});
