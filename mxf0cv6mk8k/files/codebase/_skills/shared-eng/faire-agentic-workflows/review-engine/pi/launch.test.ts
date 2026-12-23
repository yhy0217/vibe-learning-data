import assert from "node:assert/strict";
import {
  chmodSync,
  existsSync,
  mkdirSync,
  readFileSync,
  symlinkSync,
  writeFileSync,
} from "node:fs";
import { join } from "node:path";
import { test } from "node:test";
import { makeLayout, tempDir } from "../src/testing/layout.ts";
import {
  AGENT_SETTINGS,
  BASH_TOOL_NAME,
  PICKER_TOOL_NAMES,
  WRITER_TOOL_NAMES,
  ReviewerFailed,
  type ReviewerLaunch,
  TOOL_NAMES,
  UnsafeLayout,
  launchReviewer,
  launchSkillPicker,
  launchStep,
  piArgs,
} from "./launch.ts";

const PI_BUILTIN_TOOLS = [
  "read",
  "bash",
  "edit",
  "write",
  "grep",
  "find",
  "ls",
];
const ALIAS = ".stored_answers/code-review-orchestrator/backend_pr_42";

const FAKE_PI = join(tempDir(), "fake-pi");
writeFileSync(
  FAKE_PI,
  '#!/bin/sh\nprintf "%s" "$FAKE_STDOUT"\n[ -n "$FAKE_ENV_OUT" ] && env > "$FAKE_ENV_OUT"\n[ -n "$FAKE_SLEEP" ] && exec sleep "$FAKE_SLEEP"\nexit "${FAKE_EXIT:-0}"\n',
);
chmodSync(FAKE_PI, 0o755);

const SETTLED = [
  { type: "message_end", message: { role: "assistant", stopReason: "stop" } },
  { type: "agent_settled", aborted: false },
];

function jsonl(events: object[]): string {
  return events.map((e) => `${JSON.stringify(e)}\n`).join("");
}

function launch(
  extra: Partial<ReviewerLaunch> = {},
  fake: Record<string, string> = {},
): ReviewerLaunch {
  const layout = makeLayout();
  return {
    piBin: FAKE_PI,
    checkout: layout.checkout,
    skillsRoot: layout.skills,
    artifactDir: layout.artifacts,
    artifactAlias: ALIAS,
    jobDir: join(layout.base, "job"),
    runId: "unit",
    model: "faux/faux-1",
    lens: { skill_id: "review-retries", triggered_by: [] },
    systemPrompt: "SYSTEM",
    prompt: "PROMPT",
    providerEnv: { FAKE_STDOUT: jsonl(SETTLED), ...fake },
    ...extra,
  };
}

test("pi gets only Faire's tools: an explicit allowlist and no built-in tools", () => {
  const args = piArgs(launch(), "/s", "/a");
  assert.ok(args.includes("--no-builtin-tools"));
  const at = args.indexOf("--tools");
  assert.notEqual(at, -1, "--tools allowlist is missing");
  const allowed = args[at + 1].split(",");
  assert.deepEqual(allowed, TOOL_NAMES);
  for (const name of allowed) {
    assert.ok(!PI_BUILTIN_TOOLS.includes(name), `${name} is a pi built-in`);
    assert.ok(!name.includes("*"), `${name} is a pattern`);
  }
});

test("pi is started with every hardening flag and a trust-nothing agent dir", async () => {
  const l = launch();
  const args = piArgs(l, "/s", "/a");
  for (const flag of [
    "--no-extensions",
    "--no-context-files",
    "--no-skills",
    "--no-prompt-templates",
    "--no-themes",
    "--no-mcp",
    "--no-approve",
    "--offline",
  ])
    assert.ok(args.includes(flag), flag);
  assert.equal(args[args.indexOf("--agent-dir") + 1], "/a");
  assert.equal(args[args.indexOf("--session-dir") + 1], "/s");
  assert.deepEqual(args.slice(-2), ["--", "PROMPT"]);

  await assert.rejects(launchReviewer(l), ReviewerFailed);
  const settings = JSON.parse(
    readFileSync(join(l.jobDir, "agent", "settings.json"), "utf8"),
  );
  assert.deepEqual(settings, AGENT_SETTINGS);
});

test("refuses an artifact folder inside the checkout, symlink or not", async () => {
  const plain = launch();
  plain.artifactDir = join(plain.checkout, ALIAS);
  await assert.rejects(launchReviewer(plain), UnsafeLayout);

  const linked = launch();
  mkdirSync(join(linked.checkout, ".stored_answers"));
  symlinkSync("/", join(linked.checkout, ".stored_answers", "x"));
  linked.artifactDir = join(linked.checkout, ".stored_answers", "x", "tmp");
  await assert.rejects(launchReviewer(linked), UnsafeLayout);
});

test("refuses a findings folder that is a symlink", async () => {
  const l = launch();
  const victim = join(l.jobDir, "..", "outside");
  symlinkSync(victim, join(l.artifactDir, "findings"));
  await assert.rejects(launchReviewer(l), UnsafeLayout);
});

test("refuses a skills root reached through a symlink in the checkout", async () => {
  const l = launch();
  l.skillsRoot = join(l.checkout, "etc-link");
  await assert.rejects(launchReviewer(l), /symlink/);
});

test("refuses a job folder inside an allowed root, which also rules out / as a root", async () => {
  const inside = launch();
  inside.jobDir = join(inside.artifactDir, "job");
  await assert.rejects(launchReviewer(inside), /job folder is inside/);

  const slash = launch();
  slash.skillsRoot = "/";
  await assert.rejects(launchReviewer(slash), /job folder is inside/);
});

test("a non-zero exit fails the run", async () => {
  await assert.rejects(
    launchReviewer(launch({}, { FAKE_EXIT: "3" })),
    /exit code 3/,
  );
});

test("a model that stopped with an error fails the run", async () => {
  const events = [
    {
      type: "message_end",
      message: { role: "assistant", stopReason: "error" },
    },
    { type: "agent_settled", aborted: false },
  ];
  await assert.rejects(
    launchReviewer(launch({}, { FAKE_STDOUT: jsonl(events) })),
    /model stopped with error/,
  );
});

test("a run that never writes findings fails, even when a stale findings file was there", async () => {
  const l = launch();
  const stale = join(l.artifactDir, "findings", "review-retries.json");
  mkdirSync(join(stale, ".."), { recursive: true });
  writeFileSync(stale, "{}");
  await assert.rejects(launchReviewer(l), /never wrote its findings/);
  assert.ok(!existsSync(stale));
});

test("a hung pi is killed and the run fails", async () => {
  const started = Date.now();
  await assert.rejects(
    launchReviewer(launch({ timeoutMs: 300 }, { FAKE_SLEEP: "30" })),
    /timed out after 300 ms/,
  );
  assert.ok(Date.now() - started < 10_000);
});

test("the provider env cannot replace HOME, PATH or the run config", async () => {
  const envOut = join(tempDir(), "env.txt");
  const l = launch(
    {},
    {
      HOME: "/evil",
      PATH: "/evil",
      FAIRE_REVIEW_ENGINE_CONFIG: "/evil",
      FAKE_ENV_OUT: envOut,
    },
  );
  await assert.rejects(launchReviewer(l), /never wrote its findings/);
  const env = readFileSync(envOut, "utf8");
  assert.match(env, new RegExp(`^HOME=${join(l.jobDir, "home")}$`, "m"));
  assert.match(env, new RegExp(`^PATH=${process.env.PATH}$`, "m"));
  assert.match(
    env,
    new RegExp(
      `^FAIRE_REVIEW_ENGINE_CONFIG=${join(l.jobDir, "run-config.json")}$`,
      "m",
    ),
  );
});

test("the launcher refuses a second vendor's key before starting any process", async () => {
  await assert.rejects(
    launchReviewer(
      launch({
        model: "openai/gpt-6.2-sol",
        providerEnv: { OPENAI_API_KEY: "o", GEMINI_API_KEY: "g" },
      }),
    ),
    /one vendor key per process/,
  );
});

test("the launcher refuses a missing key, an unknown provider and an unknown model", async () => {
  await assert.rejects(
    launchReviewer(launch({ model: "openai/gpt-6.2-sol", providerEnv: {} })),
    /OPENAI_API_KEY is not set/,
  );
  await assert.rejects(
    launchReviewer(launch({ model: "mistral/large" })),
    /unknown provider/,
  );
  await assert.rejects(
    launchReviewer(launch({ model: "openai/gpt-0" })),
    /unknown openai model/,
  );
});

test("pi is told the provider/model reference", () => {
  const args = piArgs(launch({ model: "google/gemini-4-neon" }), "/s", "/a");
  assert.equal(args[args.indexOf("--model") + 1], "google/gemini-4-neon");
});

test("the skill picker gets only Read and Write, and its output stays in the artifact folder", async () => {
  const picker = launch({ selectionPath: "selected_context_skills.json" });
  const args = piArgs(picker, "/s", "/a");
  assert.ok(args.includes("--no-builtin-tools"));
  assert.deepEqual(
    args[args.indexOf("--tools") + 1].split(","),
    PICKER_TOOL_NAMES,
  );

  await assert.rejects(
    launchSkillPicker({
      ...picker,
      selectionPath: "selected_context_skills.json",
    }),
    /never wrote its selection/,
  );
  const config = JSON.parse(
    readFileSync(join(picker.jobDir, "run-config.json"), "utf8"),
  );
  assert.equal(
    config.output,
    join(picker.artifactDir, "selected_context_skills.json"),
  );
  for (const selectionPath of [
    join(picker.checkout, "x.json"),
    "../escape.json",
  ])
    await assert.rejects(
      launchSkillPicker({ ...launch(), selectionPath }),
      UnsafeLayout,
    );
});

test("a back-half step gets Write for its own outputs, which must sit in the artifact folder", async () => {
  const l = launch();
  const out = join(l.artifactDir, "dedup", "surviving_findings.json");
  const step = { ...l, writes: [out] };
  const args = piArgs(step, "/s", "/a");
  assert.deepEqual(
    args[args.indexOf("--tools") + 1].split(","),
    WRITER_TOOL_NAMES,
  );
  await launchStep(step);
  const config = JSON.parse(
    readFileSync(join(l.jobDir, "run-config.json"), "utf8"),
  );
  assert.deepEqual(config.writes, [out]);
  for (const writes of [
    [join(l.checkout, "dedup.json")],
    ["dedup/surviving_findings.json"],
    [l.artifactDir],
  ])
    await assert.rejects(launchStep({ ...launch(), writes }), UnsafeLayout);
});

function toolsOf(l: ReviewerLaunch): string[] {
  const args = piArgs(l, "/s", "/a");
  return args[args.indexOf("--tools") + 1].split(",");
}

test("Bash is offered to a lens only when asked, never to the picker or a writer step", async () => {
  assert.ok(!TOOL_NAMES.includes(BASH_TOOL_NAME));
  assert.deepEqual(toolsOf(launch({ bash: true })), [
    ...TOOL_NAMES,
    BASH_TOOL_NAME,
  ]);
  assert.deepEqual(
    toolsOf(launch({ bash: true, selectionPath: "selected.json" })),
    PICKER_TOOL_NAMES,
  );
  const l = launch({ bash: true });
  assert.deepEqual(
    toolsOf({ ...l, writes: [join(l.artifactDir, "out.json")] }),
    WRITER_TOOL_NAMES,
  );

  const runConfig = async (extra: Partial<ReviewerLaunch>) => {
    const step = launch(extra);
    await assert.rejects(launchReviewer(step), /never wrote its findings/);
    return JSON.parse(
      readFileSync(join(step.jobDir, "run-config.json"), "utf8"),
    ) as Record<string, unknown>;
  };
  assert.equal((await runConfig({ bash: true })).bash, true);
  assert.ok(!("bash" in (await runConfig({}))), "off adds nothing");
});

function reply(usage: Record<string, unknown>, stopReason = "toolUse") {
  return {
    type: "message_end",
    message: { role: "assistant", stopReason, usage },
  };
}

const USAGE_EVENTS = [
  reply({
    input: 10,
    output: 5,
    cacheRead: 0,
    cacheWrite: 900,
    cacheWrite1h: 900,
    cost: { total: 0.0125 },
  }),
  { type: "turn_end", message: { role: "assistant", usage: { input: 999 } } },
  reply(
    {
      input: 2,
      output: 40,
      cacheRead: 900,
      cacheWrite: 30,
      cost: { total: 0.002 },
    },
    "stop",
  ),
  { type: "agent_settled", aborted: false },
];

test("each step passes its effort to pi as --thinking, and none when unset", () => {
  const args = piArgs(launch({ thinking: "high" }), "/s", "/a");
  assert.equal(args[args.indexOf("--thinking") + 1], "high");
  assert.ok(args.indexOf("--thinking") < args.indexOf("--"));
  assert.ok(!piArgs(launch(), "/s", "/a").includes("--thinking"));
});

test("a step's usage adds up pi's assistant messages, cache writes included", async () => {
  const run = await launchStep(
    launch({}, { FAKE_STDOUT: jsonl(USAGE_EVENTS) }),
  );
  assert.deepEqual(run.usage, {
    input: 12,
    cache_read: 900,
    cache_write: 930,
    cache_write_1h: 900,
    output: 45,
    usd: 0.0145,
  });
});

test("a failed step keeps the usage pi reported before it failed", async () => {
  const error = await launchReviewer(
    launch({}, { FAKE_STDOUT: jsonl(USAGE_EVENTS) }),
  ).catch((e: unknown) => e);
  assert.ok(error instanceof ReviewerFailed);
  assert.match(error.message, /never wrote its findings/);
  assert.equal(error.usage?.cache_write, 930);

  const hung = await launchReviewer(
    launch(
      { timeoutMs: 300 },
      { FAKE_STDOUT: jsonl(USAGE_EVENTS.slice(0, 1)), FAKE_SLEEP: "30" },
    ),
  ).catch((e: unknown) => e);
  assert.ok(hung instanceof ReviewerFailed);
  assert.match(hung.message, /timed out after 300 ms/);
  assert.equal(hung.usage?.cache_write, 900);
});

test("aborting a step kills pi and fails it", async () => {
  const controller = new AbortController();
  const started = Date.now();
  const pending = launchStep(
    launch({ signal: controller.signal }, { FAKE_SLEEP: "30" }),
  );
  setTimeout(() => controller.abort(new Error("review over time")), 200);
  await assert.rejects(pending, /stopped: Error: review over time/);
  assert.ok(Date.now() - started < 10_000);
});

test("only the egress CA variables pass from the parent env to pi, and only when set", async () => {
  const keys = ["NODE_EXTRA_CA_CERTS", "SSL_CERT_FILE", "HTTPS_PROXY"];
  const saved = keys.map((k) => process.env[k]);
  const run = async () => {
    const envOut = join(tempDir(), "env.txt");
    await assert.rejects(
      launchReviewer(launch({}, { FAKE_ENV_OUT: envOut })),
      /never wrote its findings/,
    );
    return readFileSync(envOut, "utf8");
  };
  try {
    process.env.NODE_EXTRA_CA_CERTS = "/corp/ca.pem";
    process.env.SSL_CERT_FILE = "/corp/bundle.pem";
    process.env.HTTPS_PROXY = "http://proxy";
    const set = await run();
    assert.match(set, /^NODE_EXTRA_CA_CERTS=\/corp\/ca\.pem$/m);
    assert.match(set, /^SSL_CERT_FILE=\/corp\/bundle\.pem$/m);
    assert.doesNotMatch(set, /HTTPS_PROXY/);
    for (const k of keys) delete process.env[k];
    const unset = await run();
    assert.doesNotMatch(unset, /NODE_EXTRA_CA_CERTS|SSL_CERT_FILE/);
  } finally {
    keys.forEach((k, i) => {
      if (saved[i] === undefined) delete process.env[k];
      else process.env[k] = saved[i];
    });
  }
});

test("onFirstReply fires once, when the first assistant reply ends", async () => {
  let calls = 0;
  const l = launch(
    { writes: [], onFirstReply: () => calls++ },
    {
      FAKE_STDOUT: jsonl([
        { type: "message_end", message: { role: "user" } },
        ...SETTLED,
        { type: "message_end", message: { role: "assistant" } },
      ]),
    },
  );
  await launchStep(l);
  assert.equal(calls, 1);
});
