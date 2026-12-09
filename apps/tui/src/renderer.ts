export type OutputFormat =
  | "auto"
  | "text"
  | "pretty"
  | "plain"
  | "json"
  | "jsonl"
  | "markdown";

export interface RenderOptions {
  format: OutputFormat;
  thinking: boolean;
  toolInput: boolean;
  verbose: boolean;
  quiet: boolean;
  maxToolOutput: number;
  full: boolean;
  color: boolean;
}

export interface Writable {
  write(chunk: string): unknown;
}

const RESET = "\u001B[0m";
const CYAN = "\u001B[36m";
const GRAY = "\u001B[90m";
const GREEN = "\u001B[32m";
const RED = "\u001B[31m";
const YELLOW = "\u001B[33m";
const MAGENTA = "\u001B[35m";

function oneLine(text: string): string {
  return text.replace(/[\r\n]+/g, " ").trim();
}

function stringify(value: unknown): string {
  try { return JSON.stringify(value); } catch { return String(value); }
}

/**
 * Renders normalized QOC events for the TUI client. Mirrors the CLI renderer
 * so both clients produce the same human and machine-readable shapes.
 */
export class EventRenderer {
  readonly format: OutputFormat;
  readonly options: RenderOptions;
  private readonly out: Writable;
  private readonly err: Writable;
  private textSeen = false;
  private thinkingOpen = false;

  constructor(options: RenderOptions, out: Writable = process.stdout, err: Writable = process.stderr) {
    this.options = options;
    this.out = out;
    this.err = err;
    this.format = options.format === "auto"
      ? (process.stdout.isTTY ? "pretty" : "plain")
      : options.format;
  }

  hasSeenText(): boolean {
    return this.textSeen;
  }

  beginTurn(): void {
    this.textSeen = false;
    this.thinkingOpen = false;
  }

  onEvent(event: any): void {
    if (!event || typeof event !== "object") return;
    if (this.format === "jsonl") {
      this.out.write(stringify(event) + "\n");
      return;
    }
    if (this.format === "json") return;
    if (this.options.quiet) return;
    if (this.format === "text") {
      this.renderText(event);
      return;
    }
    if (this.format === "markdown") {
      this.renderMarkdown(event);
      return;
    }
    this.renderRich(event);
  }

  finish(result: any, sessionId?: string): void {
    const value = result && typeof result === "object" ? result : {};
    if (this.format === "json") {
      this.out.write(JSON.stringify(value, null, 2) + "\n");
      return;
    }
    if (this.format === "jsonl") {
      this.out.write(stringify({ type: "result", ...value }) + "\n");
      return;
    }
    if (!this.textSeen) {
      const text = String(value.text ?? "");
      if (text) this.out.write(text + "\n");
    }
    if (!this.options.quiet) {
      const finish = String(value.finish ?? "");
      const input = Number(value.inputTokens ?? 0);
      const output = Number(value.outputTokens ?? 0);
      const session = sessionId ? ` session=${sessionId}` : "";
      this.err.write(this.color(GRAY, `[finish=${finish} in=${input} out=${output}${session}]\n`));
    }
  }

  printJson(value: any): void {
    if (this.format === "jsonl") {
      this.out.write(stringify(value) + "\n");
    } else {
      this.out.write(JSON.stringify(value, null, 2) + "\n");
    }
  }

  printJsonArray(value: any): void {
    if (this.format === "jsonl" && Array.isArray(value)) {
      for (const item of value) this.out.write(stringify(item) + "\n");
    } else {
      this.printJson(value);
    }
  }

  private renderText(event: any): void {
    switch (event._type) {
      case "TextDelta": {
        const text = String(event.text ?? "");
        if (text) {
          this.out.write(text);
          this.textSeen = true;
        }
        break;
      }
      case "TextEnded":
        this.out.write("\n");
        break;
      case "ReasoningStarted":
        if (this.showThinking()) this.err.write("[thinking]\n");
        break;
      case "ReasoningDelta":
        if (this.showThinking()) this.err.write(String(event.text ?? ""));
        break;
      case "ReasoningEnded":
        if (this.showThinking()) this.err.write("\n");
        break;
      case "ToolInputStarted":
        if (this.showToolInput()) this.err.write("[tool input]\n");
        break;
      case "ToolInputDelta":
        if (this.showToolInput()) this.err.write(String(event.text ?? ""));
        break;
      case "ToolInputEnded":
        if (this.showToolInput()) this.err.write("\n");
        break;
      case "LlmRequest":
      case "LlmResponse":
        if (this.options.verbose) {
          this.err.write(`[llm] ${event._type}: ${oneLine(this.truncate(String(event.body ?? ""), 200))}\n`);
        }
        break;
      case "Finished":
        if (this.options.verbose) this.err.write(`[finished] ${String(event.reason ?? "")}\n`);
        break;
      case "ToolCallRequested":
        this.err.write(`[tool] ${String(event.name ?? "")}\n`);
        if (this.showToolInput() && event.input !== undefined) {
          this.err.write(`[tool input] ${stringify(event.input)}\n`);
        }
        break;
      case "ToolResultProvided": {
        const text = this.toolResultText(event);
        if (text.trim()) this.err.write(`[tool result] ${oneLine(this.truncate(text))}\n`);
        break;
      }
      case "ToolFailed":
      case "ProviderFailed":
        this.err.write(`[error] ${String(event.message ?? "")}\n`);
        break;
      case "RetryScheduled":
        this.err.write(`[retry] attempt ${Number(event.attempt ?? 0)} in ${String(event.delay ?? "")}\n`);
        break;
      case "SubagentStarted":
        this.err.write(`[subagent] started ${String(event.agent ?? "")}\n`);
        break;
      case "SubagentFinished":
        this.err.write(`[subagent] ${String(event.state ?? "finished")}\n`);
        break;
      case "SubagentCancelled":
        this.err.write("[subagent] cancelled\n");
        break;
      default:
        break;
    }
  }

  private renderRich(event: any): void {
    switch (event._type) {
      case "TextDelta": {
        this.closeThinking();
        const text = String(event.text ?? "");
        if (text) {
          this.out.write(text);
          this.textSeen = true;
        }
        break;
      }
      case "TextEnded":
        this.out.write("\n");
        break;
      case "ReasoningStarted":
        if (this.showThinking() && !this.thinkingOpen) {
          if (this.textSeen) this.out.write("\n");
          this.out.write("\n" + this.color(MAGENTA, "⏺ Thinking") + "\n");
          this.thinkingOpen = true;
        }
        break;
      case "ReasoningDelta":
        if (this.showThinking()) {
          if (!this.thinkingOpen) {
            this.out.write("\n" + this.color(MAGENTA, "⏺ Thinking") + "\n");
            this.thinkingOpen = true;
          }
          this.out.write(this.color(GRAY, String(event.text ?? "")));
        }
        break;
      case "ReasoningEnded":
        this.closeThinking();
        break;
      case "ToolCallRequested": {
        this.closeThinking();
        const name = String(event.name ?? "unknown");
        const summary = this.toolSummary(event.input);
        this.out.write("\n" + this.color(CYAN, "⏺ Tool") + "  " + name
          + (summary ? "  " + this.color(GRAY, summary) : "") + "\n");
        if (this.showToolInput() && event.input !== undefined && event.input !== null) {
          this.writeIndentedJson(event.input, "  ");
        }
        break;
      }
      case "ToolInputStarted":
        if (this.options.verbose) this.out.write(this.color(GRAY, "  ↳ tool input\n"));
        break;
      case "ToolInputDelta":
        if (this.options.verbose) this.out.write(this.color(GRAY, String(event.text ?? "")));
        break;
      case "ToolInputEnded":
        if (this.options.verbose) this.out.write("\n");
        break;
      case "ToolResultProvided": {
        this.closeThinking();
        const text = this.truncate(this.toolResultText(event)) || "ok";
        const lines = text.split(/\r?\n/);
        this.out.write("  " + this.color(GREEN, "⎿ ") + lines[0] + "\n");
        for (let i = 1; i < lines.length; i++) this.out.write("    " + lines[i] + "\n");
        break;
      }
      case "ToolFailed":
        this.closeThinking();
        this.err.write(this.color(RED, "  ✗ tool failed: ") + String(event.message ?? "") + "\n");
        break;
      case "ProviderFailed":
        this.closeThinking();
        this.err.write(this.color(RED, "  ✗ provider failed: ") + String(event.message ?? "") + "\n");
        break;
      case "RetryScheduled":
        this.err.write(this.color(YELLOW,
          `  ⟳ retry attempt ${Number(event.attempt ?? 0)} in ${String(event.delay ?? "")}`) + "\n");
        break;
      case "SubagentStarted":
        this.err.write(this.color(CYAN, "  ↳ subagent started ") + String(event.agent ?? "") + "\n");
        break;
      case "SubagentFinished":
        this.err.write(this.color(CYAN, "  ↳ subagent ") + String(event.state ?? "finished") + "\n");
        break;
      case "SubagentCancelled":
        this.err.write(this.color(YELLOW, "  ↳ subagent cancelled") + "\n");
        break;
      case "LlmRequest":
      case "LlmResponse":
        if (this.options.verbose) {
          this.err.write(this.color(GRAY,
            `  · ${event._type}: ${oneLine(this.truncate(String(event.body ?? ""), 200))}`) + "\n");
        }
        break;
      case "Finished":
        if (this.options.verbose) {
          this.err.write(this.color(GRAY, `  ✓ finished: ${String(event.reason ?? "")}`) + "\n");
        }
        break;
      default:
        break;
    }
  }

  private renderMarkdown(event: any): void {
    switch (event._type) {
      case "TextDelta": {
        const text = String(event.text ?? "");
        if (text) {
          this.out.write(text);
          this.textSeen = true;
        }
        break;
      }
      case "TextEnded":
        this.out.write("\n");
        break;
      case "ReasoningStarted":
        if (this.showThinking()) this.out.write("\n> **Thinking**\n>\n");
        break;
      case "ReasoningDelta":
        if (this.showThinking()) this.out.write(String(event.text ?? "").replace(/\n/g, "\n> "));
        break;
      case "ReasoningEnded":
        if (this.showThinking()) this.out.write("\n");
        break;
      case "ToolCallRequested":
        this.out.write("\n**Tool `" + String(event.name ?? "") + "`**\n");
        if (this.showToolInput() && event.input !== undefined) {
          this.out.write("\n```json\n" + JSON.stringify(event.input, null, 2) + "\n```\n");
        }
        this.out.write("\n");
        break;
      case "ToolResultProvided":
        this.out.write("\n```text\n" + this.truncate(this.toolResultText(event)) + "\n```\n");
        break;
      case "ToolFailed":
      case "ProviderFailed":
        this.out.write("\n> **Error:** " + String(event.message ?? "") + "\n");
        break;
      case "RetryScheduled":
        this.out.write(`\n> **Retry** attempt ${Number(event.attempt ?? 0)} in ${String(event.delay ?? "")}\n`);
        break;
      case "SubagentStarted":
        this.out.write("\n> **Subagent** started " + String(event.agent ?? "") + "\n");
        break;
      case "SubagentFinished":
        this.out.write("\n> **Subagent** " + String(event.state ?? "finished") + "\n");
        break;
      case "SubagentCancelled":
        this.out.write("\n> **Subagent** cancelled\n");
        break;
      default:
        break;
    }
  }

  private showThinking(): boolean {
    return this.options.thinking || this.options.verbose;
  }

  private showToolInput(): boolean {
    return this.options.toolInput || this.options.verbose;
  }

  private closeThinking(): void {
    if (this.thinkingOpen) {
      this.out.write("\n");
      this.thinkingOpen = false;
    }
  }

  private toolResultText(event: any): string {
    const outcome = event?.outcome;
    if (typeof outcome === "string") return outcome;
    if (outcome && typeof outcome === "object") {
      if (typeof outcome.text === "string") return outcome.text;
      if (outcome.value !== undefined) return stringify(outcome.value);
      return stringify(outcome);
    }
    return "";
  }

  private toolSummary(input: any): string {
    if (!input || typeof input !== "object") return "";
    for (const key of ["path", "file", "command", "url", "query", "pattern"]) {
      if (input[key] !== undefined && typeof input[key] !== "object") return `${key}=${input[key]}`;
    }
    const compact = stringify(input);
    return compact.length > 120 ? compact.slice(0, 120) + "…" : compact;
  }

  private truncate(text: string, max = this.options.maxToolOutput): string {
    if (this.options.full) return text;
    if (max <= 0) return "";
    return text.length <= max ? text : text.slice(0, max) + "…";
  }

  private color(code: string, text: string): string {
    return this.format === "pretty" && this.options.color ? code + text + RESET : text;
  }

  private writeIndentedJson(value: any, indent: string): void {
    const json = JSON.stringify(value, null, 2);
    for (const line of json.split("\n")) this.out.write(indent + line + "\n");
  }
}
