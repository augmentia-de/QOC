#!/usr/bin/env bun
import { createInterface } from "node:readline";
import { QocClient, EventStream } from "./client";
import { helpText, loadConfig, parseArgs, resolveOptions, type ResolvedOptions } from "./args";
import { EventRenderer } from "./renderer";

const VERSION = "qoc-tui 0.1.0";

const delay = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));

function rendererFor(options: ResolvedOptions): EventRenderer {
  return new EventRenderer({
    format: options.format,
    thinking: options.thinking,
    toolInput: options.toolInput,
    verbose: options.verbose,
    quiet: options.quiet,
    maxToolOutput: options.maxToolOutput,
    full: options.full,
    color: options.color,
  });
}

async function runOnce(client: QocClient, options: ResolvedOptions, renderer: EventRenderer): Promise<void> {
  const text = options.rest.join(" ").trim();
  if (!text) throw new Error("usage: run <prompt>");
  const sessionId = options.session ?? (await client.createSession(options.agent)).id;
  if (options.format === "json" || options.quiet) {
    const result = await client.runPrompt(sessionId, text);
    renderer.finish(result, sessionId);
    return;
  }

  let stream: EventStream | null = null;
  renderer.beginTurn();
  try {
    stream = await client.openEvents(sessionId, (event) => renderer.onEvent(event));
  } catch (e) {
    console.error("[sse]", (e as Error).message);
  }
  try {
    const result = await client.runPrompt(sessionId, text);
    if (stream) await delay(150);
    renderer.finish(result, sessionId);
  } finally {
    stream?.close();
  }
}

async function chat(client: QocClient, options: ResolvedOptions, renderer: EventRenderer): Promise<void> {
  const sessionId = options.session ?? (await client.createSession(options.agent)).id;
  const structured = options.format === "json" || options.format === "jsonl" || options.quiet;
  if (!structured) {
    console.log("session:", sessionId);
    console.log("Type your prompt. Empty line or 'exit' to quit.");
  }

  let stream: EventStream | null = null;
  if (options.format !== "json" && !options.quiet) {
    try {
      stream = await client.openEvents(sessionId, (event) => renderer.onEvent(event));
    } catch (e) {
      console.error("[sse]", (e as Error).message);
    }
  }

  const rl = createInterface({ input: process.stdin, output: process.stdout, prompt: "qoc> " });
  rl.prompt();
  rl.on("line", async (line) => {
    const text = line.trim();
    if (!text || text === "exit" || text === "quit") {
      rl.close();
      return;
    }
    try {
      renderer.beginTurn();
      const result = await client.runPrompt(sessionId, text);
      if (stream) await delay(150);
      renderer.finish(result);
    } catch (e) {
      console.error("error:", (e as Error).message);
    }
    rl.prompt();
  });
  rl.on("close", () => {
    stream?.close();
    process.exit(0);
  });
}

async function main(): Promise<void> {
  let parsed;
  try {
    parsed = parseArgs(process.argv.slice(2));
  } catch (e) {
    console.error((e as Error).message);
    console.error("Use --help for usage.");
    process.exit(2);
  }

  const options = resolveOptions(parsed, loadConfig());
  if (options.command === "help") {
    console.log(helpText());
    return;
  }
  if (options.command === "version") {
    console.log(VERSION);
    return;
  }

  const client = new QocClient({ baseUrl: options.url, token: options.token });
  const renderer = rendererFor(options);

  switch (options.command) {
    case "health":
      renderer.printJson(await client.health());
      return;
    case "agents":
      renderer.printJsonArray((await client.listAgents()).data ?? []);
      return;
    case "sessions":
      renderer.printJsonArray((await client.listSessions()).data ?? []);
      return;
    case "run":
      await runOnce(client, options, renderer);
      return;
    case "chat":
      await chat(client, options, renderer);
      return;
    default:
      console.error("unknown command");
      process.exit(1);
  }
}

main().catch((e) => {
  console.error((e as Error).message ?? e);
  process.exit(1);
});
