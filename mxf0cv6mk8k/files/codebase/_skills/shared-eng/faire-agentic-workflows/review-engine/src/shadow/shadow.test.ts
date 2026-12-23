import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import { BuildkiteClient, type FetchFn } from "./buildkite.ts";
import { collectRows, parseSince } from "./collect.ts";
import { compare, compareByVariant, overlap } from "./compare.ts";
import { buildRow, repoOfPipeline, shadowJobs } from "./rows.ts";
import { summarize, summaryMarkdown } from "./summary.ts";
import { GithubTodays, parseCsv, todaysFromExport } from "./today.ts";

const fixture = (name: string) =>
  readFileSync(
    new URL(`../../fixtures/shadow/${name}`, import.meta.url),
    "utf8",
  );

const API = "https://api.buildkite.com/v2/organizations";
const STORAGE = "https://storage.example/";
const json = (name: string, headers: Record<string, string> = {}) =>
  new Response(fixture(name), { headers });

function pointer(artifactId: string) {
  return `${STORAGE}${artifactId}`;
}

// Serves recorded responses and fails any other request, so no test can reach a network.
function fakeBuildkite(seen: { url: string; auth: boolean }[] = []): FetchFn {
  const stored: Record<string, string> = {
    "art-run": "run-ok.json",
    "art-keep": "surviving.json",
    "art-drop": "filtered.json",
    "art-run-102": "run-timeout.json",
    "art-run-7": "run-council.json",
    "art-keep-7": "surviving.json",
  };
  return (async (input: string | URL | Request, init?: RequestInit) => {
    const url = String(input);
    const headers = new Headers(init?.headers);
    seen.push({ url, auth: headers.has("authorization") });
    if (url === `${API}`) return json("organizations.json");
    if (url.startsWith(`${API}/faire/pipelines?`))
      return json("pipelines.json");
    if (url.includes("/dev-backend-faire-review-pi-shadow/builds?")) {
      return json("builds-backend.json");
    }
    if (url.includes("/dev-web-faire-review-pi-shadow/builds?")) {
      return json("builds-web.json");
    }
    if (url.includes("/jobs/job-shadow-101/artifacts?")) {
      return json("artifacts-job-shadow-101.json");
    }
    if (url.includes("/jobs/job-shadow-102/artifacts?")) {
      return json("artifacts-job-shadow-102.json");
    }
    if (url.includes("/jobs/job-shadow-7/artifacts?")) {
      return json("artifacts-job-shadow-7.json");
    }
    if (url.includes("/artifacts?")) return json("artifacts-empty.json");
    const download = /artifacts\/([^/]+)\/download$/.exec(url);
    if (download !== null) {
      return new Response(null, {
        status: 302,
        headers: { location: pointer(download[1] as string) },
      });
    }
    if (url.startsWith(STORAGE)) {
      const name = stored[url.slice(STORAGE.length)];
      if (name !== undefined) return json(name);
    }
    throw new Error(`unexpected request ${url}`);
  }) as FetchFn;
}

async function collected() {
  const seen: { url: string; auth: boolean }[] = [];
  const rows = await collectRows({
    client: new BuildkiteClient({ token: "t", fetch: fakeBuildkite(seen) }),
    since: new Date("2026-12-01T00:00:00Z"),
  });
  return { rows, seen };
}

test("one row per shadow job, with cost, tokens, steps, findings and approval", async () => {
  const { rows } = await collected();
  assert.equal(rows.length, 5);
  const ok = rows.find((r) => r.job_id === "job-shadow-101");
  assert.ok(ok);
  assert.equal(ok.repo, "backend");
  assert.equal(ok.pr, "500");
  assert.equal(ok.head_sha, "aaaa1111aaaa1111aaaa1111aaaa1111aaaa1111");
  assert.equal(ok.status, "ok");
  assert.equal(ok.duration_s, 450);
  assert.equal(ok.cost_usd, 0.55);
  assert.equal(ok.cache_read_tokens, 45000);
  assert.equal(ok.cache_write_tokens, 10000);
  assert.deepEqual(
    ok.steps.map((s) => [s.step, s.usd]),
    [
      ["pick-skills", 0.01],
      ["lens-security", 0.5],
      ["grading", 0.04],
    ],
  );
  assert.deepEqual(ok.models, [
    "claude-haiku-4-5",
    "claude-sonnet-4-5",
    "gemini-decision-1",
  ]);
  assert.equal(ok.findings_kept, 2);
  assert.equal(ok.findings_dropped, 1);
  assert.equal(ok.approval, false);
  assert.deepEqual(ok.kept[0], {
    file: "src/Orders.kt",
    start_line: 40,
    end_line: 44,
    skill: "security/injection",
  });
});

test("failures are classified, a retried job is ignored, and a quiet pass is skipped", async () => {
  const { rows } = await collected();
  const by = (id: string) => rows.find((r) => r.job_id === id);
  assert.equal(by("job-shadow-102")?.status, "failed");
  assert.equal(by("job-shadow-102")?.failure_reason, "review_timeout");
  assert.equal(by("job-shadow-102")?.cost_usd, 0.3);
  assert.equal(by("job-shadow-104")?.failure_reason, "no_run_json");
  assert.equal(by("job-shadow-103")?.status, "skipped");
  assert.equal(by("job-shadow-7-old"), undefined);
  assert.equal(by("job-shadow-7")?.status, "ok");
});

test("the API token goes to Buildkite only, never to the storage redirect", async () => {
  const { seen } = await collected();
  const storage = seen.filter((s) => s.url.startsWith(STORAGE));
  assert.ok(storage.length > 0);
  assert.ok(storage.every((s) => !s.auth));
  assert.ok(seen.filter((s) => s.url.startsWith(API)).every((s) => s.auth));
});

test("the summary counts runs, failures, cost percentiles, cache-write share and approval", async () => {
  const { rows } = await collected();
  const { overall, by_repo } = summarize(rows);
  assert.equal(overall.runs, 4);
  assert.equal(overall.skipped, 1);
  assert.equal(overall.failed, 2);
  assert.deepEqual(overall.failures_by_reason, {
    review_timeout: 1,
    no_run_json: 1,
  });
  assert.equal(overall.cost_p50, 0.3);
  assert.equal(overall.cost_p90, 0.55);
  assert.ok(Math.abs(overall.cost_total - 1.05) < 1e-9);
  assert.ok(Math.abs((overall.cache_write_share ?? 0) - 40000 / 92800) < 1e-9);
  assert.equal(overall.findings_per_run, 2);
  assert.equal(overall.approval_rate, 0.5);
  assert.deepEqual(Object.keys(by_repo), ["backend", "web"]);
  assert.equal(by_repo.web?.runs, 1);
  assert.match(summaryMarkdown(summarize(rows)), /\| \*\*all\*\* \| 4 \|/);
});

test("rows carry the variant, empty when run.json has none, and the summary splits by it", async () => {
  const { rows } = await collected();
  const by = (id: string) => rows.find((r) => r.job_id === id);
  assert.equal(by("job-shadow-101")?.variant, "baseline");
  assert.deepEqual(by("job-shadow-101")?.variant_config, {
    lens_model: "claude-sonnet-4-5",
  });
  assert.equal(by("job-shadow-7")?.variant, "council-sol");
  assert.equal(by("job-shadow-102")?.variant, "");
  const { by_variant, by_repo_variant } = summarize(rows);
  assert.deepEqual(Object.keys(by_variant), [
    "(none)",
    "baseline",
    "council-sol",
  ]);
  assert.equal(by_variant.baseline?.cost_total, 0.55);
  assert.equal(by_variant["council-sol"]?.approval_rate, 1);
  assert.equal(by_variant["council-sol"]?.findings_per_run, 2);
  assert.ok(by_repo_variant["web / council-sol"]);
});

test("grader and verify verdicts are compared per verified finding", async () => {
  const { rows } = await collected();
  const council = rows.find((r) => r.job_id === "job-shadow-7");
  assert.equal(council?.verdicts_compared, 3);
  assert.equal(council?.verdicts_agreed, 2);
  const { by_variant } = summarize(rows);
  assert.ok(
    Math.abs((by_variant["council-sol"]?.verdict_agreement_rate ?? 0) - 2 / 3) <
      1e-9,
  );
  assert.equal(by_variant.baseline?.verdict_agreement_rate, null);
});

test("a malformed artifact fails loudly and names the file", () => {
  const build = JSON.parse(fixture("builds-web.json"))[0];
  const job = { id: "j", state: "passed", exit_status: 0 };
  const run = JSON.parse(fixture("run-council.json"));
  const row = (files: Record<string, string>) =>
    buildRow("dev-web-faire-review-pi-shadow", build, job, files);
  assert.throws(() => row({ runJson: "{" }), /^Error: engine\/run\.json: /);
  assert.throws(
    () => row({ runJson: fixture("run-ok.json"), surviving: "{}" }),
    /conflict\/surviving_findings\.json: findings must be a list/,
  );
  run.verdicts[0].verifier = { reason: "no call" };
  assert.throws(
    () => row({ runJson: JSON.stringify(run) }),
    /verdicts\[0\] needs grader\.keep and verifier\.keep/,
  );
});

test("overlap matches file and lines within 3 lines, one to one", () => {
  const engine = [
    { file: "a.kt", start_line: 10, end_line: 12, skill: null },
    { file: "a.kt", start_line: 11, end_line: 11, skill: null },
    { file: "b.kt", start_line: 1, end_line: 1, skill: null },
  ];
  const today = [
    { file: "a.kt", start_line: 15, end_line: 16 },
    { file: "b.kt", start_line: 6, end_line: 6 },
  ];
  assert.equal(overlap(engine, today), 1);
  assert.equal(
    overlap([engine[2] as (typeof engine)[0]], [today[0] as (typeof today)[0]]),
    0,
  );
});

test("the comparison joins the engine run to today's review on the same head sha", async () => {
  const { rows } = await collected();
  const csv = [
    "REPO,PR_NUMBER,SHA,PATH,START_LINE,END_LINE",
    'backend,500,aaaa1111aaaa1111aaaa1111aaaa1111aaaa1111,"src/Orders.kt",43,43',
    "backend,500,aaaa1111aaaa1111aaaa1111aaaa1111aaaa1111,src/Other.kt,5,6",
    "backend,500,0000000000000000000000000000000000000000,src/Old.kt,1,1",
  ].join("\n");
  const todays = todaysFromExport(csv, false);
  const rowsOut = compare(
    rows.filter((r) => r.repo === "backend" && r.pr === "500"),
    todays,
  );
  assert.equal(rowsOut.length, 1);
  assert.equal(rowsOut[0]?.variant, "baseline");
  assert.deepEqual(compareByVariant(rowsOut).baseline, {
    prs: 1,
    engine_failed: 0,
    today_findings: 2,
    engine_findings: 2,
    overlap: 1,
    engine_only: 1,
    today_only: 1,
    overlap_of_today: 0.5,
    overlap_of_engine: 0.5,
  });
  assert.deepEqual(
    {
      today: rowsOut[0]?.today_findings,
      kept: rowsOut[0]?.engine_findings,
      overlap: rowsOut[0]?.overlap,
      engineOnly: rowsOut[0]?.engine_only,
      todayOnly: rowsOut[0]?.today_only,
      engineApproved: rowsOut[0]?.engine_approved,
      todayApproved: rowsOut[0]?.today_approved,
    },
    {
      today: 2,
      kept: 2,
      overlap: 1,
      engineOnly: 1,
      todayOnly: 1,
      engineApproved: false,
      todayApproved: null,
    },
  );
});

test("CSV export parsing handles quotes and CRLF", () => {
  assert.deepEqual(parseCsv('A,B\r\n"x,1","he said ""hi"""\r\n'), [
    { a: "x,1", b: 'he said "hi"' },
  ]);
});

test("GitHub source reads faire-review[bot] comments and review at the head sha", async () => {
  const sha = "aaaa1111";
  const bot = { login: "faire-review[bot]" };
  const pages: Record<string, unknown[]> = {
    comments: [
      { user: bot, commit_id: sha, path: "a.kt", line: 20, start_line: 18 },
      {
        user: bot,
        commit_id: "older",
        original_commit_id: "older",
        path: "a.kt",
        line: 1,
      },
      { user: { login: "alice" }, commit_id: sha, path: "a.kt", line: 2 },
    ],
    reviews: [
      { user: bot, commit_id: sha, state: "COMMENTED" },
      { user: bot, commit_id: sha, state: "APPROVED" },
    ],
  };
  const github = new GithubTodays({
    token: "g",
    owner: "Faire",
    fetch: (async (input: string | URL | Request) => {
      const url = String(input);
      assert.ok(
        url.startsWith("https://api.github.com/repos/Faire/backend/pulls/500/"),
      );
      return Response.json(
        url.includes("/comments") ? pages.comments : pages.reviews,
      );
    }) as FetchFn,
  });
  assert.deepEqual(await github.forPr("backend", "500", sha), {
    findings: [{ file: "a.kt", start_line: 18, end_line: 20 }],
    approved: true,
  });
});

test("--since accepts durations and ISO times", () => {
  const now = new Date("2026-12-01T12:00:00Z");
  assert.equal(
    parseSince("24h", now).toISOString(),
    "2026-11-30T12:00:00.000Z",
  );
  assert.equal(
    parseSince("90m", now).toISOString(),
    "2026-12-01T10:30:00.000Z",
  );
  assert.equal(
    parseSince("2026-11-01", now).toISOString(),
    "2026-11-01T00:00:00.000Z",
  );
  assert.throws(() => parseSince("yesterday", now), /--since/);
});

test("a rate-limited response is retried after Retry-After", async () => {
  let calls = 0;
  const slept: number[] = [];
  const client = new BuildkiteClient({
    token: "t",
    sleep: async (ms) => void slept.push(ms),
    fetch: (async () => {
      calls++;
      return calls === 1
        ? new Response("slow down", {
            status: 429,
            headers: { "retry-after": "2" },
          })
        : json("organizations.json");
    }) as FetchFn,
  });
  assert.equal(await client.orgSlug(), "faire");
  assert.deepEqual(slept, [2000]);
});

test("a PR with no rows in the export still counts, with no findings from today", async () => {
  const { rows } = await collected();
  const out = compare(
    rows,
    todaysFromExport("REPO,PR_NUMBER,SHA,PATH,START_LINE,END_LINE", false),
  );
  const ran = rows.filter((r) => r.pr !== null && r.status !== "skipped");
  assert.ok(out.length > 0);
  assert.equal(
    out.length,
    new Set(ran.map((r) => `${r.repo}#${r.pr}@${r.head_sha}|${r.variant}`))
      .size,
  );
  for (const c of out) assert.equal(c.today_findings, 0);
});

test("an empty end_line falls back to start_line, and an empty start_line fails loudly", () => {
  const head = "REPO,PR_NUMBER,SHA,PATH,START_LINE,END_LINE";
  const [today] = [
    ...todaysFromExport(`${head}\nbackend,1,abc,a.kt,7,`, false).values(),
  ];
  assert.deepEqual(
    today?.findings.map((f) => [f.start_line, f.end_line]),
    [[7, 7]],
  );
  assert.throws(
    () => todaysFromExport(`${head}\nbackend,1,abc,a.kt,,`, false),
    /missing a required column/,
  );
});

test("matches pi-shadow pipelines, skips sample jobs, and reads triggered build metadata", () => {
  assert.equal(repoOfPipeline("dev-backend-faire-review-pi-shadow"), "backend");
  assert.equal(repoOfPipeline("dev-backend-faire-review"), null);

  const jobs = shadowJobs({
    number: 1,
    web_url:
      "https://buildkite.com/faire/dev-backend-faire-review-pi-shadow/builds/1",
    state: "passed",
    commit: "aaaa",
    created_at: "2026-12-03T12:00:00Z",
    jobs: [
      {
        id: "sample",
        type: "script",
        name: ":test_tube: pi review engine shadow sample",
        step_key: "pi-review-engine-shadow-sample",
        state: "passed",
      },
      {
        id: "sample-no-key",
        type: "script",
        name: "pi-review-engine-shadow-sample",
        state: "passed",
      },
      {
        id: "shadow",
        type: "script",
        name: ":test_tube: pi review engine (shadow)",
        step_key: "pi-review-engine-shadow",
        state: "passed",
      },
    ],
  });
  assert.deepEqual(
    jobs.map((j) => j.id),
    ["shadow"],
  );

  const triggered = buildRow(
    "dev-faire-databricks-client-faire-review-pi-shadow",
    {
      number: 9,
      web_url:
        "https://buildkite.com/faire/dev-faire-databricks-client-faire-review-pi-shadow/builds/9",
      state: "failed",
      commit: "abcd1234",
      created_at: "2026-12-03T12:00:00Z",
      message: "pi review engine shadow: faire_databricks_client#123",
      env: {
        BUILDKITE_PULL_REQUEST: "123",
        FAIRE_REVIEW_PI_SHADOW_VARIANT: "council-sol",
      },
      pull_request: null,
    },
    { id: "j-9", state: "failed", exit_status: 1 },
    {},
  );
  assert.equal(triggered.repo, "faire_databricks_client");
  assert.equal(triggered.pr, "123");
  assert.equal(triggered.variant, "council-sol");
  assert.equal(triggered.failure_reason, "no_run_json");

  const fromMessageOnly = buildRow(
    "dev-backend-faire-review-pi-shadow",
    {
      number: 10,
      web_url:
        "https://buildkite.com/faire/dev-backend-faire-review-pi-shadow/builds/10",
      state: "passed",
      commit: "efgh5678",
      created_at: "2026-12-03T12:05:00Z",
      message: "pi review engine shadow: backend#77",
      pull_request: null,
    },
    { id: "j-10", state: "passed", exit_status: 0 },
    {},
  );
  assert.equal(fromMessageOnly.repo, "backend");
  assert.equal(fromMessageOnly.pr, "77");
});
