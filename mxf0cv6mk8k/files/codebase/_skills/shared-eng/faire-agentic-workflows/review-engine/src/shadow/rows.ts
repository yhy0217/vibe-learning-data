import type {
  BuildkiteArtifact,
  BuildkiteBuild,
  BuildkiteJob,
} from "./buildkite.ts";

const SHADOW_JOB = "pi-review-engine-shadow";
const SHADOW_JOB_NAME = /(?:^|[\s:])pi-review-engine-shadow(?:$|\s)/;
const PIPELINE = /^dev-(.+)-faire-review-pi-shadow$/;
const SHADOW_MESSAGE = /^pi review engine shadow:\s*([^\s#]+)#(\d+)$/;

export type KeptFinding = {
  file: string;
  start_line: number;
  end_line: number;
  skill: string | null;
};

export type StepRow = {
  step: string;
  kind: string;
  model: string;
  status: string;
  usd: number | null;
};

export type ShadowRow = {
  repo: string;
  pr: string | null;
  head_sha: string;
  build_url: string;
  build_number: number;
  pipeline: string;
  job_id: string;
  job_state: string;
  // skipped: the job ran but the engine wrote nothing (PR not sampled)
  status: "ok" | "failed" | "skipped";
  failure_reason: string | null;
  duration_s: number | null;
  cost_usd: number | null;
  unpriced_steps: string[];
  input_tokens: number | null;
  output_tokens: number | null;
  cache_read_tokens: number | null;
  cache_write_tokens: number | null;
  cache_write_1h_tokens: number | null;
  steps: StepRow[];
  models: string[];
  findings_kept: number | null;
  findings_dropped: number | null;
  kept: KeptFinding[];
  approval: boolean | null;
  approval_reasons: string[];
  variant: string;
  variant_config: unknown;
  // Grader and verifier verdicts on the same finding, when run.json carries both.
  verdicts_compared: number | null;
  verdicts_agreed: number | null;
};

export function repoOfPipeline(slug: string): string | null {
  return PIPELINE.exec(slug)?.[1] ?? null;
}

// Jobs still scheduled, running or canceled have no result yet, so they are
// left out rather than counted as failed runs.
const FINISHED = new Set(["passed", "failed", "timed_out"]);

export function shadowJobs(build: BuildkiteBuild): BuildkiteJob[] {
  return (build.jobs ?? []).filter(
    (job) =>
      job.type === "script" &&
      !job.retried &&
      FINISHED.has(job.state ?? "") &&
      (job.step_key === SHADOW_JOB ||
        (!job.step_key && SHADOW_JOB_NAME.test(job.name ?? ""))),
  );
}

export function findArtifact(
  artifacts: BuildkiteArtifact[],
  suffix: string,
): BuildkiteArtifact | undefined {
  return artifacts.find(
    (a) => a.path === suffix || a.path.endsWith(`/${suffix}`),
  );
}

type Json = Record<string, unknown>;

// council-sol's run.json carries one verdict per verified finding, with the
// grader's call and the verify step's call. Other variants have none.
function verdictAgreement(
  run: Json,
): Pick<ShadowRow, "verdicts_compared" | "verdicts_agreed"> {
  if (run.verdicts === undefined) {
    return { verdicts_compared: null, verdicts_agreed: null };
  }
  if (!Array.isArray(run.verdicts)) {
    throw new Error("run.json verdicts must be a list");
  }
  const agreed = run.verdicts.filter((v: Json, i: number) => {
    const grader = (v?.grader as Json | undefined)?.keep;
    const verifier = (v?.verifier as Json | undefined)?.keep;
    if (typeof grader !== "boolean" || typeof verifier !== "boolean") {
      throw new Error(
        `run.json verdicts[${i}] needs grader.keep and verifier.keep`,
      );
    }
    return grader === verifier;
  }).length;
  return { verdicts_compared: run.verdicts.length, verdicts_agreed: agreed };
}

function count(value: unknown): number | null {
  return typeof value === "number" && Number.isFinite(value) ? value : null;
}

function parse(text: string, name: string): Json {
  try {
    return JSON.parse(text) as Json;
  } catch (error) {
    throw new Error(`${name}: ${(error as Error).message}`);
  }
}

function findingsOf(text: string | undefined, name: string): Json[] | null {
  if (text === undefined) return null;
  const findings = parse(text, name).findings;
  if (!Array.isArray(findings))
    throw new Error(`${name}: findings must be a list`);
  return findings as Json[];
}

function keptFinding(f: Json): KeptFinding | null {
  const range = f.line_range;
  if (typeof f.file_path !== "string" || !Array.isArray(range)) return null;
  const [start, end] = range as number[];
  if (!Number.isInteger(start) || !Number.isInteger(end)) return null;
  return {
    file: f.file_path,
    start_line: start as number,
    end_line: end as number,
    skill: typeof f.skill_id === "string" ? f.skill_id : null,
  };
}

function seconds(job: BuildkiteJob): number | null {
  if (!job.started_at || !job.finished_at) return null;
  const ms = Date.parse(job.finished_at) - Date.parse(job.started_at);
  return Number.isFinite(ms) ? ms / 1000 : null;
}

function failureReason(
  job: BuildkiteJob,
  runError: string | undefined,
): string {
  if (runError !== undefined) {
    return /timed out/i.test(runError) ? "review_timeout" : "engine_error";
  }
  if (job.exit_status === 124) return "review_timeout";
  return "no_run_json";
}

export type ShadowFiles = {
  runJson?: string;
  surviving?: string;
  filtered?: string;
};

function nonEmptyPr(value: string | number | null | undefined): string | null {
  if (value === null || value === undefined) return null;
  const text = String(value).trim();
  return text === "" || text === "false" ? null : text;
}

// Shadow runs execute in a triggered pipeline where build.pull_request is null
// and underscored repo names are hyphenated in the pipeline slug, so fall back
// to the trigger's build env and message.
function buildMetadata(
  pipeline: string,
  build: BuildkiteBuild,
): { repo: string; pr: string | null; variant: string } {
  const fromMessage = SHADOW_MESSAGE.exec(build.message?.trim() ?? "");
  const repo = fromMessage?.[1] ?? repoOfPipeline(pipeline) ?? pipeline;
  const pr =
    nonEmptyPr(build.pull_request?.id) ??
    nonEmptyPr(build.env?.BUILDKITE_PULL_REQUEST) ??
    fromMessage?.[2] ??
    null;
  const envVariant = build.env?.FAIRE_REVIEW_PI_SHADOW_VARIANT;
  const variant = typeof envVariant === "string" ? envVariant.trim() : "";
  return { repo, pr, variant };
}

export function buildRow(
  pipeline: string,
  build: BuildkiteBuild,
  job: BuildkiteJob,
  files: ShadowFiles,
): ShadowRow {
  const meta = buildMetadata(pipeline, build);
  const row: ShadowRow = {
    repo: meta.repo,
    pr: meta.pr,
    head_sha: build.commit,
    build_url: build.web_url,
    build_number: build.number,
    pipeline,
    job_id: job.id,
    job_state: job.state ?? "unknown",
    status: "failed",
    failure_reason: null,
    duration_s: seconds(job),
    cost_usd: null,
    unpriced_steps: [],
    input_tokens: null,
    output_tokens: null,
    cache_read_tokens: null,
    cache_write_tokens: null,
    cache_write_1h_tokens: null,
    steps: [],
    models: [],
    findings_kept: null,
    findings_dropped: null,
    kept: [],
    approval: null,
    approval_reasons: [],
    variant: meta.variant,
    variant_config: null,
    verdicts_compared: null,
    verdicts_agreed: null,
  };

  if (files.runJson === undefined) {
    if (job.state === "passed" && job.exit_status === 0) {
      row.status = "skipped";
    } else {
      row.failure_reason = failureReason(job, undefined);
    }
    return row;
  }

  const run = parse(files.runJson, "engine/run.json");
  if (typeof run.variant === "string" && run.variant !== "") {
    row.variant = run.variant;
  }
  row.variant_config = run.variant_config ?? null;
  const steps = Array.isArray(run.steps) ? (run.steps as Json[]) : [];
  row.steps = steps.map((s) => ({
    step: String(s.step),
    kind: String(s.kind),
    model: String(s.model),
    status: String(s.status),
    usd: count((s.usage as Json | undefined)?.usd),
  }));
  row.models = [...new Set(row.steps.map((s) => s.model))].sort();

  const cost = run.cost as Json | undefined;
  if (cost !== undefined) {
    row.cost_usd = count(cost.usd);
    row.input_tokens = count(cost.input);
    row.output_tokens = count(cost.output);
    row.cache_read_tokens = count(cost.cache_read);
    row.cache_write_tokens = count(cost.cache_write);
    row.cache_write_1h_tokens = count(cost.cache_write_1h);
    row.unpriced_steps = Array.isArray(cost.unpriced_steps)
      ? (cost.unpriced_steps as string[])
      : [];
  }

  if (run.status === "failed") {
    row.failure_reason = failureReason(job, String(run.error ?? ""));
    return row;
  }

  row.status = "ok";
  Object.assign(row, verdictAgreement(run));
  const approval = run.approval as Json | undefined;
  if (typeof approval?.approve === "boolean") row.approval = approval.approve;
  row.approval_reasons = Array.isArray(approval?.reasons)
    ? (approval.reasons as string[])
    : [];

  const surviving = findingsOf(
    files.surviving,
    "conflict/surviving_findings.json",
  );
  const filtered = findingsOf(
    files.filtered,
    "conflict/filtered_findings.json",
  );
  if (surviving !== null) {
    row.findings_kept = surviving.length;
    row.kept = surviving.map((f) => {
      const kept = keptFinding(f);
      if (kept === null)
        throw new Error(
          `conflict/surviving_findings.json has a finding with no usable file_path and line_range: ${JSON.stringify(f).slice(0, 200)}`,
        );
      return kept;
    });
  }
  if (filtered !== null) row.findings_dropped = filtered.length;
  return row;
}
