import { readFileSync } from "node:fs";
import { homedir } from "node:os";
import { join } from "node:path";

export type OutputFormat = "auto" | "text" | "pretty" | "plain" | "json" | "jsonl" | "markdown";
export type ColorMode = "auto" | "always" | "never";
export type Command = "health" | "agents" | "sessions" | "run" | "chat" | "help" | "version";

export interface TuiConfig {
  url?: string;
  token?: string;
  format?: OutputFormat;
  color?: ColorMode;
  thinking?: boolean;
  toolInput?: boolean;
  verbose?: boolean;
  quiet?: boolean;
  maxToolOutput?: number;
  full?: boolean;
  agent?: string;
  session?: string;
}

export interface ParsedArgs {
  command: Command;
  rest: string[];
  url?: string;
  token?: string;
  format?: OutputFormat;
  color?: ColorMode;
  noColor?: boolean;
  thinking?: boolean;
  toolInput?: boolean;
  verbose?: boolean;
  quiet?: boolean;
  maxToolOutput?: number;
  full?: boolean;
  agent?: string;
  session?: string;
}

export interface ResolvedOptions {
  command: Command;
  rest: string[];
  url: string;
  token?: string;
  format: OutputFormat;
  color: boolean;
  thinking: boolean;
  toolInput: boolean;
  verbose: boolean;
  quiet: boolean;
  maxToolOutput: number;
  full: boolean;
  agent: string;
  session?: string;
}

const FORMATS: OutputFormat[] = ["auto", "text", "pretty", "plain", "json", "jsonl", "markdown"];
const COLORS: ColorMode[] = ["auto", "always", "never"];

function parseFormat(value: string | undefined): OutputFormat | undefined {
  if (value === undefined) return undefined;
  const normalized = value.toLowerCase();
  if (!FORMATS.includes(normalized as OutputFormat)) {
    throw new Error(`unknown format '${value}' (expected ${FORMATS.join("|")})`);
  }
  return normalized as OutputFormat;
}

function parseColor(value: string | undefined): ColorMode | undefined {
  if (value === undefined) return undefined;
  const normalized = value.toLowerCase();
  if (!COLORS.includes(normalized as ColorMode)) {
    throw new Error(`unknown color mode '${value}' (expected ${COLORS.join("|")})`);
  }
  return normalized as ColorMode;
}

function parseBool(value: string | undefined): boolean | undefined {
  if (value === undefined) return undefined;
  return ["1", "true", "yes", "on"].includes(value.toLowerCase());
}

function parseNumber(value: string | undefined, name: string): number | undefined {
  if (value === undefined) return undefined;
  const parsed = Number(value);
  if (!Number.isFinite(parsed) || parsed < 0) throw new Error(`${name} must be a non-negative number`);
  return Math.floor(parsed);
}

export function parseArgs(argv: string[]): ParsedArgs {
  const result: ParsedArgs = { command: "help", rest: [] };
  let command: Command | undefined;
  let endOptions = false;

  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (!endOptions && arg === "--") {
      endOptions = true;
      continue;
    }
    if (!endOptions && (arg === "-h" || arg === "--help")) {
      result.command = "help";
      return result;
    }
    if (!endOptions && (arg === "-V" || arg === "--version")) {
      result.command = "version";
      return result;
    }
    if (!endOptions && (arg === "--json")) {
      result.format = "json";
      continue;
    }
    if (!endOptions && (arg === "--thinking" || arg === "--tool-input" || arg === "--verbose"
      || arg === "--quiet" || arg === "--full" || arg === "--no-color")) {
      if (arg === "--thinking") result.thinking = true;
      if (arg === "--tool-input") result.toolInput = true;
      if (arg === "--verbose") result.verbose = true;
      if (arg === "--quiet") result.quiet = true;
      if (arg === "--full") result.full = true;
      if (arg === "--no-color") result.noColor = true;
      continue;
    }
    if (!endOptions && (arg === "-u" || arg === "--url" || arg === "-t" || arg === "--token"
      || arg === "--format" || arg === "--color" || arg === "--max-tool-output"
      || arg === "-a" || arg === "--agent" || arg === "-s" || arg === "--session")) {
      const value = argv[++i];
      if (value === undefined) throw new Error(`missing value for ${arg}`);
      switch (arg) {
        case "-u":
        case "--url": result.url = value; break;
        case "-t":
        case "--token": result.token = value; break;
        case "--format": result.format = parseFormat(value); break;
        case "--color": result.color = parseColor(value); break;
        case "--max-tool-output": result.maxToolOutput = parseNumber(value, "--max-tool-output"); break;
        case "-a":
        case "--agent": result.agent = value; break;
        case "-s":
        case "--session": result.session = value; break;
      }
      continue;
    }
    if (!endOptions && arg.startsWith("-")) {
      throw new Error(`unknown option ${arg}`);
    }
    if (!command) {
      const normalized = arg.toLowerCase();
      const commands: Command[] = ["health", "agents", "sessions", "run", "chat", "help", "version"];
      if (!commands.includes(normalized as Command)) {
        throw new Error(`unknown command '${arg}'`);
      }
      command = normalized as Command;
      result.command = command;
    } else {
      result.rest.push(arg);
    }
  }
  return result;
}

export function loadConfig(env: NodeJS.ProcessEnv = process.env): TuiConfig {
  const base = env.XDG_CONFIG_HOME && env.XDG_CONFIG_HOME.trim()
    ? env.XDG_CONFIG_HOME.trim()
    : join(homedir(), ".config");
  const path = join(base, "qoc", "tui.json");
  try {
    const parsed = JSON.parse(readFileSync(path, "utf8"));
    if (!parsed || typeof parsed !== "object") return {};
    const config: TuiConfig = {};
    if (typeof parsed.url === "string") config.url = parsed.url;
    if (typeof parsed.token === "string") config.token = parsed.token;
    if (typeof parsed.format === "string") config.format = parseFormat(parsed.format);
    if (typeof parsed.color === "string") config.color = parseColor(parsed.color);
    if (typeof parsed.thinking === "boolean") config.thinking = parsed.thinking;
    if (typeof parsed.toolInput === "boolean") config.toolInput = parsed.toolInput;
    if (typeof parsed.verbose === "boolean") config.verbose = parsed.verbose;
    if (typeof parsed.quiet === "boolean") config.quiet = parsed.quiet;
    if (typeof parsed.maxToolOutput === "number") config.maxToolOutput = parsed.maxToolOutput;
    if (typeof parsed.full === "boolean") config.full = parsed.full;
    if (typeof parsed.agent === "string") config.agent = parsed.agent;
    if (typeof parsed.session === "string") config.session = parsed.session;
    return config;
  } catch {
    return {};
  }
}

export function resolveOptions(
  parsed: ParsedArgs,
  config: TuiConfig = {},
  env: NodeJS.ProcessEnv = process.env,
  tty: boolean = Boolean(process.stdout.isTTY),
): ResolvedOptions {
  const configuredFormat = parsed.format ?? parseFormat(env.QOC_FORMAT) ?? config.format ?? "auto";
  const format = configuredFormat === "auto" ? (tty ? "pretty" : "plain") : configuredFormat;
  const configuredColor = parsed.noColor || env.NO_COLOR
    ? "never"
    : (parsed.color ?? parseColor(env.QOC_COLOR) ?? config.color ?? "auto");
  const color = format === "pretty" && (configuredColor === "always"
    || (configuredColor === "auto" && tty && !env.NO_COLOR));
  const maxToolOutput = parsed.maxToolOutput
    ?? parseNumber(env.QOC_MAX_TOOL_OUTPUT, "QOC_MAX_TOOL_OUTPUT")
    ?? config.maxToolOutput
    ?? 300;

  return {
    command: parsed.command,
    rest: parsed.rest,
    url: parsed.url ?? env.QOC_URL ?? config.url ?? "http://localhost:8080",
    token: parsed.token ?? env.QOC_TOKEN ?? config.token,
    format,
    color,
    thinking: Boolean(parsed.thinking ?? parseBool(env.QOC_THINKING) ?? config.thinking),
    toolInput: Boolean(parsed.toolInput ?? parseBool(env.QOC_TOOL_INPUT) ?? config.toolInput),
    verbose: Boolean(parsed.verbose ?? parseBool(env.QOC_VERBOSE) ?? config.verbose),
    quiet: Boolean(parsed.quiet ?? parseBool(env.QOC_QUIET) ?? config.quiet),
    maxToolOutput,
    full: Boolean(parsed.full ?? parseBool(env.QOC_FULL) ?? config.full),
    agent: parsed.agent ?? config.agent ?? "build",
    session: parsed.session ?? config.session,
  };
}

export function helpText(): string {
  return `Usage: qoc-tui [options] <command> [args]

Commands:
  health                 Server health
  agents                 List agents as JSON
  sessions               List sessions as JSON
  run <prompt>           One-shot prompt
  chat                   Interactive REPL

Options:
  -u, --url <url>        QOC server URL (default: http://localhost:8080)
  -t, --token <token>    Bearer token
      --format <fmt>     auto|text|pretty|plain|json|jsonl|markdown
      --thinking         Show model reasoning
      --tool-input       Show tool arguments
      --verbose          Show all diagnostic events
      --quiet            Print only the final result
      --color <mode>     auto|always|never
      --no-color         Disable ANSI colors
      --max-tool-output  Maximum tool result characters
      --full             Do not truncate tool results
  -a, --agent <name>     Agent for run/chat (default: build)
  -s, --session <id>     Reuse an existing session
      --json             Shortcut for --format json
  -h, --help             Show this help
  -V, --version          Show version`;
}
