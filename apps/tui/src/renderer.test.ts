import { describe, expect, test } from "bun:test";
import { EventRenderer, type RenderOptions } from "./renderer";

function renderer(overrides: Partial<RenderOptions> = {}) {
  let out = "";
  let err = "";
  const options: RenderOptions = {
    format: "pretty",
    thinking: false,
    toolInput: false,
    verbose: false,
    quiet: false,
    maxToolOutput: 20,
    full: false,
    color: false,
    ...overrides,
  };
  const r = new EventRenderer(options, { write: (s: string) => { out += s; } },
    { write: (s: string) => { err += s; } });
  return { renderer: r, out: () => out, err: () => err };
}

describe("EventRenderer", () => {
  test("text mode keeps the legacy shape and does not duplicate the result", () => {
    const c = renderer({ format: "text" });
    c.renderer.onEvent({ _type: "TextDelta", text: "hi" });
    c.renderer.onEvent({ _type: "TextEnded" });
    c.renderer.onEvent({ _type: "ToolCallRequested", name: "read" });
    c.renderer.finish({ text: "hi", finish: "NORMAL", inputTokens: 1, outputTokens: 2 }, "s1");
    expect(c.out()).toBe("hi\n");
    expect(c.err()).toContain("[tool] read");
    expect(c.err()).toContain("[finish=NORMAL in=1 out=2 session=s1]");
  });

  test("pretty mode shows tool and result blocks", () => {
    const c = renderer();
    c.renderer.onEvent({ _type: "ToolCallRequested", name: "read", input: { path: "src/Foo.ts" } });
    c.renderer.onEvent({ _type: "ToolResultProvided", outcome: { text: "line1\nline2" } });
    c.renderer.finish({ text: "done", finish: "NORMAL" }, "s1");
    expect(c.out()).toContain("⏺ Tool  read");
    expect(c.out()).toContain("path=src/Foo.ts");
    expect(c.out()).toContain("⎿ line1");
    expect(c.out()).toContain("line2");
    expect(c.out()).toContain("done");
    expect(c.out()).not.toContain("\u001B[");
  });

  test("thinking is hidden by default and shown when enabled", () => {
    const hidden = renderer();
    hidden.renderer.onEvent({ _type: "ReasoningDelta", text: "secret" });
    expect(hidden.out()).not.toContain("secret");

    const shown = renderer({ thinking: true });
    shown.renderer.onEvent({ _type: "ReasoningStarted" });
    shown.renderer.onEvent({ _type: "ReasoningDelta", text: "secret" });
    shown.renderer.onEvent({ _type: "ReasoningEnded" });
    expect(shown.out()).toContain("Thinking");
    expect(shown.out()).toContain("secret");
  });

  test("tool input is opt-in", () => {
    const hidden = renderer();
    hidden.renderer.onEvent({ _type: "ToolCallRequested", name: "read", input: { path: "src/Foo.ts" } });
    expect(hidden.out()).toContain("path=src/Foo.ts");
    expect(hidden.out()).not.toContain('"path": "src/Foo.ts"');

    const shown = renderer({ toolInput: true });
    shown.renderer.onEvent({ _type: "ToolCallRequested", name: "read", input: { path: "src/Foo.ts" } });
    expect(shown.out()).toContain('"path": "src/Foo.ts"');
  });

  test("jsonl emits one event per line and a final result", () => {
    const c = renderer({ format: "jsonl" });
    c.renderer.onEvent({ _type: "TextDelta", text: "hi" });
    c.renderer.finish({ text: "hi", finish: "NORMAL", inputTokens: 1, outputTokens: 2 }, "s1");
    const lines = c.out().trim().split("\n");
    expect(lines.length).toBe(2);
    expect(lines[0]).toContain('"_type":"TextDelta"');
    expect(lines[1]).toContain('"type":"result"');
    expect(lines[1]).toContain('"finish":"NORMAL"');
  });

  test("json suppresses events and prints the final object", () => {
    const c = renderer({ format: "json" });
    c.renderer.onEvent({ _type: "TextDelta", text: "hi" });
    c.renderer.finish({ text: "hi", finish: "NORMAL" });
    expect(c.out()).toContain('"text": "hi"');
    expect(c.out()).toContain('"finish": "NORMAL"');
  });

  test("quiet prints only the final text", () => {
    const c = renderer({ quiet: true, thinking: true, toolInput: true });
    c.renderer.onEvent({ _type: "ReasoningDelta", text: "secret" });
    c.renderer.onEvent({ _type: "ToolCallRequested", name: "read" });
    c.renderer.finish({ text: "done", finish: "NORMAL" }, "s1");
    expect(c.out()).toBe("done\n");
    expect(c.err()).toBe("");
  });

  test("truncates tool results", () => {
    const c = renderer();
    c.renderer.onEvent({ _type: "ToolResultProvided", outcome: { text: "123456789012345678901234567890" } });
    expect(c.out()).toContain("…");
    expect(c.out()).not.toContain("123456789012345678901234567890");
  });
});
