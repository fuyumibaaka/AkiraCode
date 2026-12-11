#!/usr/bin/env node
import fs from "node:fs";
import path from "node:path";
import os from "node:os";
import readline from "node:readline";
import { execSync } from "node:child_process";

const CONFIG_DIR = path.join(os.homedir(), ".akiracode");
const CONFIG_FILE = path.join(CONFIG_DIR, "config.json");
const SKILLS_DIR = path.join(CONFIG_DIR, "skills");

function loadConfig() {
  if (!fs.existsSync(CONFIG_FILE)) {
    return {
      baseUrl: process.env.AKIRA_BASE_URL || "https://api.openai.com/v1",
      apiKey: process.env.AKIRA_API_KEY || "",
      model: process.env.AKIRA_MODEL || ""
    };
  }
  return JSON.parse(fs.readFileSync(CONFIG_FILE, "utf8"));
}

function saveConfig(cfg) {
  fs.mkdirSync(CONFIG_DIR, { recursive: true });
  fs.writeFileSync(CONFIG_FILE, JSON.stringify(cfg, null, 2));
}

function loadSkills(cwd) {
  const dirs = [SKILLS_DIR, path.join(cwd, ".akiracode", "skills")];
  const skills = [];
  for (const dir of dirs) {
    if (!fs.existsSync(dir)) continue;
    for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
      if (!entry.isDirectory()) continue;
      const file = path.join(dir, entry.name, "SKILL.md");
      if (fs.existsSync(file)) {
        const text = fs.readFileSync(file, "utf8");
        const nameMatch = text.match(/^name:\s*(.+)$/m);
        const descMatch = text.match(/^description:\s*(.+)$/m);
        skills.push({
          name: (nameMatch?.[1] || entry.name).trim(),
          description: (descMatch?.[1] || "").trim(),
          path: file
        });
      }
    }
  }
  return skills;
}

async function fetchModels(cfg) {
  const url = `${cfg.baseUrl.replace(/\/+$/, "")}/models`;
  const res = await fetch(url, {
    headers: cfg.apiKey ? { Authorization: `Bearer ${cfg.apiKey}` } : {}
  });
  if (!res.ok) throw new Error(`HTTP ${res.status}: ${await res.text()}`);
  const data = await res.json();
  return (data.data || []).map((m) => m.id).sort();
}

const TOOLS = [
  {
    type: "function",
    function: {
      name: "read_file",
      description: "Read file contents",
      parameters: { type: "object", properties: { path: { type: "string" } }, required: ["path"] }
    }
  },
  {
    type: "function",
    function: {
      name: "write_file",
      description: "Write file contents",
      parameters: { type: "object", properties: { path: { type: "string" }, content: { type: "string" } }, required: ["path", "content"] }
    }
  },
  {
    type: "function",
    function: {
      name: "run_command",
      description: "Run shell command in current workspace",
      parameters: { type: "object", properties: { command: { type: "string" } }, required: ["command"] }
    }
  },
  {
    type: "function",
    function: {
      name: "read_skill",
      description: "Read SKILL.md by path or name",
      parameters: { type: "object", properties: { name: { type: "string" } }, required: ["name"] }
    }
  }
];

function executeTool(name, args, cwd, skills) {
  try {
    if (name === "read_file") {
      const target = path.resolve(cwd, args.path);
      return fs.readFileSync(target, "utf8").slice(0, 12000);
    }
    if (name === "write_file") {
      const target = path.resolve(cwd, args.path);
      fs.mkdirSync(path.dirname(target), { recursive: true });
      fs.writeFileSync(target, args.content);
      return `Wrote ${target}`;
    }
    if (name === "run_command") {
      return execSync(args.command, { cwd, encoding: "utf8", timeout: 60000 }).slice(0, 10000);
    }
    if (name === "read_skill") {
      const found = skills.find((s) => s.name === args.name || s.path === args.name);
      const target = found ? found.path : args.name;
      return fs.readFileSync(target, "utf8");
    }
    return `Unknown tool: ${name}`;
  } catch (e) {
    return `Tool error: ${e.message}`;
  }
}

async function runPrompt(cfg, prompt) {
  const cwd = process.cwd();
  const skills = loadSkills(cwd);
  const skillText = skills.map((s) => `- ${s.name} (${s.path}): ${s.description}`).join("\n");
  const messages = [
    {
      role: "system",
      content: `You are AkiraCode CLI.\nWorkspace: ${cwd}\n${skillText ? `\nActive Skills:\n${skillText}` : ""}`
    },
    { role: "user", content: prompt }
  ];

  for (let step = 0; step < 10; step++) {
    const url = `${cfg.baseUrl.replace(/\/+$/, "")}/chat/completions`;
    const res = await fetch(url, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        ...(cfg.apiKey ? { Authorization: `Bearer ${cfg.apiKey}` } : {})
      },
      body: JSON.stringify({ model: cfg.model, messages, tools: TOOLS, tool_choice: "auto" })
    });
    if (!res.ok) throw new Error(`HTTP ${res.status}: ${await res.text()}`);
    const data = await res.json();
    const msg = data.choices?.[0]?.message;
    if (!msg) break;
    messages.push(msg);

    if (msg.content) process.stdout.write(`${msg.content}\n`);
    if (!msg.tool_calls || msg.tool_calls.length === 0) break;

    for (const tc of msg.tool_calls) {
      const args = JSON.parse(tc.function.arguments || "{}");
      console.error(`[tool] ${tc.function.name}(${JSON.stringify(args)})`);
      const out = executeTool(tc.function.name, args, cwd, skills);
      messages.push({ role: "tool", tool_call_id: tc.id, content: String(out) });
    }
  }
}

async function main() {
  const [, , cmd, ...rest] = process.argv;
  const cfg = loadConfig();

  if (cmd === "config") {
    const [baseUrl, apiKey, model] = rest;
    if (!baseUrl) {
      console.log(JSON.stringify({ ...cfg, apiKey: cfg.apiKey ? "***" : "" }, null, 2));
      return;
    }
    saveConfig({ baseUrl, apiKey: apiKey || cfg.apiKey, model: model || cfg.model });
    console.log("Saved AkiraCode CLI config to", CONFIG_FILE);
    return;
  }

  if (cmd === "models") {
    const models = await fetchModels(cfg);
    console.log(models.join("\n"));
    return;
  }

  if (cmd === "skills") {
    const skills = loadSkills(process.cwd());
    if (skills.length === 0) console.log("No skills installed in", SKILLS_DIR);
    else skills.forEach((s) => console.log(`${s.name}\t${s.path}\t${s.description}`));
    return;
  }

  if (cmd === "run" && rest.length > 0) {
    await runPrompt(cfg, rest.join(" "));
    return;
  }

  if (cmd === "--help" || cmd === "-h") {
    console.log(`AkiraCode CLI
Usage:
  node akiracode.mjs config <baseUrl> <apiKey> [model]
  node akiracode.mjs models
  node akiracode.mjs skills
  node akiracode.mjs run "<prompt>"
  node akiracode.mjs            # interactive REPL`);
    return;
  }

  const rl = readline.createInterface({ input: process.stdin, output: process.stdout });
  console.log(`AkiraCode CLI (model=${cfg.model || "unset"}) — type 'exit' to quit`);
  const ask = () =>
    rl.question("\nakira> ", async (line) => {
      if (!line || line.trim() === "exit") return rl.close();
      try {
        await runPrompt(cfg, line.trim());
      } catch (err) {
        console.error("Error:", err.message);
      }
      ask();
    });
  ask();
}

main().catch((err) => {
  console.error(err.message);
  process.exit(1);
});
