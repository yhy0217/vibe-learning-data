import { execFileSync } from "node:child_process";
import {
  cpSync,
  existsSync,
  lstatSync,
  mkdirSync,
  mkdtempSync,
  readFileSync,
  realpathSync,
  renameSync,
  rmSync,
  writeFileSync,
} from "node:fs";
import { tmpdir } from "node:os";
import { dirname, isAbsolute, join, relative, resolve, sep } from "node:path";
import {
  type Card,
  type CardSet,
  InvalidCards,
  cardScope,
  cardSet,
  cardsKey,
  cutterPrompt,
  parseCutCards,
  validateCardSet,
} from "./cards.ts";
import { isWithin } from "./confine.ts";
import {
  type ReviewerLaunch,
  ReviewerFailed,
  type StepRun,
  launchReviewer,
  launchSkillPicker,
  launchStep,
} from "../pi/launch.ts";
import {
  type RunCost,
  type StepUsage,
  type TurnUsage,
  addUsage,
  emptyUsage,
  runCost,
  turnsFromEvents,
} from "./cost.ts";
import { DECISION_MODEL, type DecisionClient } from "./decisions.ts";
import {
  type EngineTrace,
  type Lens,
  findingsStem,
  promptHash,
} from "./findings.ts";
import type { ChooseModel, ProviderName, StepRef } from "./models.ts";
import {
  BREADTH_ID,
  type LensSpec,
  type PlanName,
  type RuleCards,
  type SkillEntry,
  lensPlan,
  preferPiSkillFiles,
  rulesSkills,
  splitReaderFindings,
} from "./plan.ts";
import {
  type Approval,
  type BriefPool,
  type PoolResult,
  approval,
  briefPoolPrompt,
  parsePoolReview,
  poolResultFromFiles,
} from "./pool.ts";
import {
  type Mode,
  type PostingContext,
  type PostingReport,
  type ReviewState,
  checkPostingGuard,
  postingReport,
  posts,
  runPosting,
  scriptEnv,
} from "./posting.ts";
import { operationsFiles, writeOperationsFiles } from "./operations.ts";
import {
  STAND_IN_SKILL,
  lensSystemPrompt,
  prContext,
  skillBrief,
} from "./pyramid.ts";
import type { CardsTarget } from "./run-config.ts";
import type { PyramidOptions, VariantConfig } from "./variants.ts";
import {
  DECLARED_OUTPUTS,
  DEFAULT_PYTHON,
  type Env,
  type Python,
  RENDER_PROMPT,
  runPython,
  runScript,
} from "./scripts.ts";
import {
  type CatalogSkill,
  type SkillPicker,
  pickSkillsByDecision,
} from "./skill-picking.ts";

export type ReviewOptions = {
  checkout: string;
  repo: string;
  base?: string;
  head?: string;
  pr?: number;
  prMetadataFrom?: string;
  lenses?: SkillEntry[];
  findingsFrom?: string;
  artifactRoot?: string;
  artifactsOut?: string;
  plan?: PlanName;
  mode?: string;
  allowPosting?: boolean;
  env?: Env;
  findingTypeBadges?: boolean;
  apiBaseUrl?: string;
  piBin: string;
  skillsRoot: string;
  chooseModel: ChooseModel;
  concurrency?: number;
  runId: string;
  python?: Python;
  jobRoot?: string;
  extraExtensions?: string[];
  pools?: BriefPool[];
  skillPicker?: SkillPicker;
  decide?: DecisionClient;
  lensTimeoutMs?: number;
  reviewTimeoutMs?: number;
  variant?: { name: string; config: VariantConfig };
  // Milliseconds since the epoch, for step durations and run timestamps.
  now?: () => number;
};

export type StepRecord = {
  step: string;
  kind: StepRef["kind"];
  model: string;
  prompt_hash: string;
  thinking?: string;
  status: "ok" | "failed";
  error?: string;
  // A lens refused once and run again: the refusal, and both runs' usage
  // and duration.
  retried_after?: string;
  usage: StepUsage;
  turns?: TurnUsage[];
  engine_traces?: EngineTrace[];
  // Milliseconds since the epoch, so concurrent steps' wall time is exact.
  started_at_ms: number;
  // The model step's own run, from rendering its operation prompt to its
  // record: not queueing, a pyramid lens's prompt built before it, or the warm
  // wait. A refusal retry sums both runs. A lens whose prompt could not be
  // built records the time spent building it.
  duration_ms: number;
  // Stopped by its own timeout or by the whole review's.
  timed_out?: true;
  // The step's declared outputs in today's profile that the engine knows
  // exactly, e.g. how many comments check_unresolved_comments left open.
  outputs?: Record<string, number>;
};

type UntimedStep = Omit<StepRecord, "started_at_ms" | "duration_ms">;

// One orchestrator script run through script(). `op` is the id of the
// operation in code-review-orchestrator.yaml that runs it in the same role.
// render_prompt.py and the posting scripts (in posting.json) are not here.
export type ScriptStep = {
  op: string;
  script: string;
  status: "ok" | "failed";
  duration_ms: number;
  output?: Record<string, unknown>;
  error?: string;
  timed_out?: true;
};

// One graded finding the verify step judged, beside the grader's call.
export type VerifyVerdict = {
  finding: string;
  idx: number;
  raised_by: string;
  grader: { keep: boolean };
  verifier: {
    keep: boolean;
    model: string;
    reason: string;
    engine_trace: EngineTrace;
  };
};

type VariantRecord = { variant?: string; variant_config?: VariantConfig };

export type CardsRecord = {
  skill_id: string;
  file: string;
  cards: number;
  cached: boolean;
};

type UnresolvedComment = Record<string, unknown> & { url?: string };

export type ReviewResult = VariantRecord & {
  run_id: string;
  status: "ok";
  mode: Mode;
  started_at: string;
  finished_at: string;
  pr?: number;
  review_state: ReviewState;
  artifact_dir: string;
  checkout_copy: string;
  plan: PlanName | "back-half" | "none";
  rule_cards?: CardsRecord[];
  failed_lenses: string[];
  steps: StepRecord[];
  script_steps: ScriptStep[];
  pools: PoolResult[];
  unresolved_comments?: UnresolvedComment[];
  approval: Approval;
  posting?: PostingReport;
  cost: RunCost;
  verdicts?: VerifyVerdict[];
};

export type FailedRun = VariantRecord & {
  run_id: string;
  status: "failed";
  mode: Mode;
  started_at: string;
  finished_at: string;
  error: string;
  steps: StepRecord[];
  script_steps: ScriptStep[];
  cost: RunCost;
};

export class ReviewTimedOut extends Error {
  constructor(ms: number) {
    super(`the whole review timed out after ${ms} ms`);
    this.name = "ReviewTimedOut";
  }
}

const STAGE_DIRS = [
  "graded",
  "dedup",
  "grading",
  "conflict",
  "verify",
  "summaries",
  "comments",
  "finding_types",
  "pools",
  "engine",
];

// What fetch_pr_metadata.py writes, plus its stdout summary. A stored copy
// of these stands in for the fetch in a mode that posts nothing.
const PR_METADATA_FILES = [
  "pr.diff",
  "changed_files.txt",
  "changed_lines.json",
  "pr_summary.json",
  "pr_comments.json",
  "prior_summaries.json",
];
// Earlier code that today's review prompts tell a lens to read. The fetch
// writes none of them when the head was already reviewed.
const PR_METADATA_STAGED = ["review_base", "pr_base", "pr_full.diff"];
const PR_METADATA_SUMMARY = "fetch_pr_metadata.json";

type PrMetadata = Record<string, unknown> & {
  already_reviewed: boolean;
  needs_reemission: boolean;
  rebase_of_reviewed?: boolean;
  blocking_eligible_count?: number;
};

const BACK_HALF_INPUTS = [
  "pr.diff",
  "changed_lines.json",
  "generated_files.txt",
  "review_sets.json",
  "pr_comments.json",
  "pr_summary.json",
  "selected_skills_merged.json",
  "findings",
];

type Run = {
  options: ReviewOptions;
  env: Env;
  checkout: string;
  artifactDir: string;
  alias: string;
  at: (name: string) => string;
  promptPath: (name: string) => string;
  vars: Record<string, unknown>;
  systemPrompt: string;
  python: Python;
  jobRoot: string;
  steps: StepRecord[];
  scriptSteps: ScriptStep[];
  picked: SkillEntry[];
  now: () => number;
  signal: AbortSignal;
  verdicts?: VerifyVerdict[];
};

type Scripted = Pick<
  Run,
  "python" | "checkout" | "signal" | "env" | "scriptSteps" | "now"
>;

function msSince(now: () => number, start: number): number {
  return Math.max(0, Math.round(now() - start));
}

function timestamp(now: () => number): string {
  return new Date(now()).toISOString();
}

// Scripts run one at a time, so recording each as it ends keeps call order.
// A failed script is recorded, then its error goes on as before.
export async function script(
  run: Scripted,
  name: string,
  args: Record<string, string>,
  op: string = name,
): Promise<Record<string, unknown>> {
  const start = run.now();
  try {
    const output = await runScript(
      run.python,
      name,
      args,
      run.checkout,
      run.signal,
      run.env,
    );
    run.scriptSteps.push({
      op,
      script: name,
      status: "ok",
      duration_ms: msSince(run.now, start),
      output,
    });
    return output;
  } catch (error) {
    run.scriptSteps.push({
      op,
      script: name,
      status: "failed",
      duration_ms: msSince(run.now, start),
      error: (error as Error).message,
      ...timedOut(run.signal),
    });
    throw error;
  }
}

function timedOut(signal: AbortSignal, error?: unknown): { timed_out?: true } {
  return signal.reason instanceof ReviewTimedOut ||
    (error instanceof ReviewerFailed && error.timedOut)
    ? { timed_out: true }
    : {};
}

async function timed(
  run: Pick<Run, "now">,
  step: () => Promise<UntimedStep>,
): Promise<StepRecord> {
  const start = run.now();
  const rec = await step();
  return { ...rec, started_at_ms: start, duration_ms: msSince(run.now, start) };
}

export async function mapLimit<T, R>(
  items: T[],
  limit: number,
  fn: (item: T) => Promise<R>,
): Promise<R[]> {
  if (!Number.isInteger(limit) || limit < 1) {
    throw new Error(`concurrency must be a positive integer, got ${limit}`);
  }
  const results: R[] = new Array(items.length);
  let next = 0;
  const worker = async () => {
    while (next < items.length) {
      const i = next++;
      results[i] = await fn(items[i]);
    }
  };
  await Promise.all(
    Array.from({ length: Math.min(limit, items.length) }, worker),
  );
  return results;
}

function removeCheckoutCopy(checkout: string, target: string): void {
  assertNoSymlinks(checkout, target);
  rmSync(target, { recursive: true, force: true });
}

// After the last model step, the tree goes where today's pipeline leaves it,
// so the corpus scorer and replay read it unchanged.
function copyIntoCheckout(
  artifactDir: string,
  checkout: string,
  target: string,
): void {
  removeCheckoutCopy(checkout, target);
  mkdirSync(dirname(target), { recursive: true });
  cpSync(artifactDir, target, { recursive: true });
}

function assertNoSymlinks(checkout: string, dir: string): void {
  let path = checkout;
  for (const part of relative(checkout, dir).split(sep)) {
    path = join(path, part);
    if (existsSync(path) && lstatSync(path).isSymbolicLink()) {
      throw new Error(
        `${path} is a symlink; the artifact folder must be a real directory`,
      );
    }
  }
}

async function render(
  run: Scripted & Pick<Run, "jobRoot">,
  name: string,
  part: string[],
  vars: Record<string, unknown>,
): Promise<string> {
  const varsPath = join(run.jobRoot, `vars-${name}.json`);
  writeFileSync(varsPath, JSON.stringify(vars));
  return runPython(
    run.python,
    RENDER_PROMPT,
    [...part, "--vars", varsPath],
    run.checkout,
    run.signal,
    run.env,
  );
}

type PromptSource =
  | {
      operation: string;
      vars?: Record<string, unknown>;
      replace?: [from: string, to: string];
    }
  | { text: string; systemPrompt?: string };

function retarget(prompt: string, [from, to]: [string, string]): string {
  if (!prompt.includes(from)) {
    throw new Error(`the rendered prompt does not name ${from}`);
  }
  return prompt.replaceAll(from, to);
}

// A step's output: a lens's findings file (the default), files a writer step
// must leave, or the skill picker's selection file.
type StepOutput =
  | { writes: string[]; cards?: CardsTarget }
  | { selection: string };

// Each step is recorded as it ends, so a review that fails part way still
// has a record of what it paid for.
async function modelStep(
  run: Run,
  step: StepRef,
  source: PromptSource,
  lens: Lens,
  output?: StepOutput,
  onFirstReply?: () => void,
): Promise<StepRecord> {
  const rec = await runModelStep(run, step, source, lens, output, onFirstReply);
  run.steps.push(rec);
  return rec;
}

function runModelStep(
  run: Run,
  step: StepRef,
  source: PromptSource,
  lens: Lens,
  output?: StepOutput,
  onFirstReply?: () => void,
): Promise<StepRecord> {
  return timed(run, () =>
    untimedModelStep(run, step, source, lens, output, onFirstReply),
  );
}

async function untimedModelStep(
  run: Run,
  step: StepRef,
  source: PromptSource,
  lens: Lens,
  output?: StepOutput,
  onFirstReply?: () => void,
): Promise<UntimedStep> {
  const name = `${step.kind}-${findingsStem(step.id)}`;
  let model = "";
  let prompt = "";
  let thinking: string | undefined;
  try {
    const choice = run.options.chooseModel(step);
    model = choice.model;
    thinking = choice.thinking;
    if ("text" in source) prompt = source.text;
    else {
      prompt = await render(run, name, ["--operation", source.operation], {
        ...run.vars,
        ...source.vars,
      });
      if (source.replace !== undefined)
        prompt = retarget(prompt, source.replace);
    }
    const launch: ReviewerLaunch = {
      piBin: run.options.piBin,
      checkout: run.checkout,
      skillsRoot: run.options.skillsRoot,
      artifactDir: run.artifactDir,
      artifactAlias: run.alias,
      jobDir: join(run.jobRoot, name),
      runId: run.options.runId,
      model,
      lens,
      systemPrompt:
        "text" in source && source.systemPrompt !== undefined
          ? source.systemPrompt
          : run.systemPrompt,
      prompt,
      providerEnv: choice.providerEnv,
      extraExtensions: run.options.extraExtensions,
      thinking: choice.thinking,
      signal: run.signal,
      ...(onFirstReply === undefined ? {} : { onFirstReply }),
      ...(step.kind === "lens" && run.options.lensTimeoutMs !== undefined
        ? { timeoutMs: run.options.lensTimeoutMs }
        : {}),
      ...(step.kind === "lens" &&
      output === undefined &&
      run.options.variant?.config.bash === true
        ? { bash: true as const }
        : {}),
    };
    let done: StepRun;
    if (output === undefined) done = await launchReviewer(launch);
    else if ("selection" in output)
      done = await launchSkillPicker({
        ...launch,
        selectionPath: output.selection,
      });
    else
      done = await launchStep({
        ...launch,
        writes: output.writes,
        ...(output.cards === undefined ? {} : { cards: output.cards }),
      });
    const missing =
      output !== undefined && "writes" in output
        ? output.writes.filter((p) => !existsSync(p))
        : [];
    const turns = turnsFromEvents(done.events);
    if (missing.length > 0) {
      return {
        ...record(step, model, prompt, done.usage, thinking, {
          error: `the step did not write ${missing.join(", ")}`,
        }),
        turns,
      };
    }
    return { ...record(step, model, prompt, done.usage, thinking), turns };
  } catch (error) {
    const usage =
      error instanceof ReviewerFailed && error.usage !== undefined
        ? error.usage
        : emptyUsage();
    return record(step, model, prompt, usage, thinking, {
      error: (error as Error).message,
      ...timedOut(run.signal, error),
    });
  }
}

function record(
  step: StepRef,
  model: string,
  prompt: string,
  usage: StepUsage,
  thinking: string | undefined,
  failure?: { error: string; timed_out?: true },
): UntimedStep {
  return {
    step: step.id,
    kind: step.kind,
    model,
    prompt_hash: prompt === "" ? "" : promptHash(prompt),
    ...(thinking === undefined ? {} : { thinking }),
    status: failure === undefined ? "ok" : "failed",
    ...(failure ?? {}),
    usage,
  };
}

function requireOk(rec: StepRecord): void {
  if (rec.status === "failed") {
    throw new Error(`${rec.kind} step ${rec.step} failed: ${rec.error}`);
  }
}

async function frontHalf(run: Run): Promise<SkillEntry[]> {
  const { options, at } = run;
  if (options.pr === undefined) {
    await script(run, "fetch_sha_metadata", {
      "commit-sha": options.head as string,
      "base-sha": options.base as string,
      "diff-out": at("pr.diff"),
      "changed-files-out": at("changed_files.txt"),
      "changed-lines-out": at("changed_lines.json"),
      "summary-out": at("pr_summary.json"),
      "comments-out": at("pr_comments.json"),
    });
  }
  await script(run, "filter_generated_files", {
    "changed-files": at("changed_files.txt"),
    "repo-dir": ".",
    summary: at("pr_summary.json"),
    "reviewable-out": at("reviewable_files.txt"),
    "generated-out": at("generated_files.txt"),
    diff: at("pr.diff"),
    "trimmed-diff-out": at("pr_trimmed.diff"),
  });
  await restoreTrustedSkills(run);
  if (options.lenses === undefined) await selectSkills(run);
  else
    writeFileSync(
      at("selected_skills_merged.json"),
      `${JSON.stringify({ merged_skills: options.lenses }, null, 2)}\n`,
    );
  const sets = await script(run, "compute_review_sets", {
    "merged-skills": at("selected_skills_merged.json"),
    "reviewable-files": at("reviewable_files.txt"),
    "repo-dir": ".",
    "out-path": at("selected_skills_with_review_sets.json"),
    "review-sets-out": at("review_sets.json"),
  });
  run.picked.push(...(sets.merged_skills as SkillEntry[]));
  return preferPiSkillFiles(
    sets.merged_skills as SkillEntry[],
    run.checkout,
    options.skillsRoot,
  );
}

// Today's selection: trigger-based discovery and the catalog as commands, a
// picker over the catalog, and merge_skill_selections.py to union the two.
async function selectSkills(run: Run): Promise<void> {
  const { at } = run;
  await script(run, "discover_skills", {
    "changed-files": at("reviewable_files.txt"),
    diff: at("pr.diff"),
    "repo-dir": ".",
    "out-path": at("selected_skills_deterministic.json"),
  });
  const { catalog } = (await script(run, "build_skill_catalog", {
    "repo-dir": ".",
  })) as { catalog: string };
  rmSync(at("selected_context_skills.json"), { force: true });
  let rec: StepRecord;
  if ((run.options.skillPicker ?? "decision") === "haiku") {
    rec = await modelStep(
      run,
      { kind: "pick", id: "select_context_skills" },
      {
        operation: "select_context_skills",
        vars: { build_skill_catalog: { catalog } },
      },
      { skill_id: "skill_picker", triggered_by: [] },
      { selection: "selected_context_skills.json" },
    );
  } else {
    rec = await timed(run, () => decisionPick(run, catalog));
    run.steps.push(rec);
  }
  requireOk(rec);
  const selected = countOf(at("selected_context_skills.json"), "skills");
  if (selected !== undefined) rec.outputs = { selected_count: selected };
  await script(run, "merge_skill_selections", {
    "deterministic-path": at("selected_skills_deterministic.json"),
    "dynamic-path": at("selected_context_skills.json"),
    "out-path": at("selected_skills_merged.json"),
  });
}

// How many entries `key` lists in a JSON file, or undefined if it lists none.
function countOf(path: string, key: string): number | undefined {
  try {
    const list = readJson(path)[key];
    return Array.isArray(list) ? list.length : undefined;
  } catch {
    return undefined;
  }
}

async function decisionPick(run: Run, catalog: string): Promise<UntimedStep> {
  const step: StepRef = { kind: "pick", id: "select_context_skills" };
  const model = `google/${DECISION_MODEL}`;
  try {
    if (run.options.decide === undefined) {
      throw new Error(
        "no decision client: pass one, or set FAIRE_REVIEW_SKILL_PICKER=haiku",
      );
    }
    const pick = await pickSkillsByDecision({
      catalog: (JSON.parse(catalog) as { skills: CatalogSkill[] }).skills,
      diff: readFileSync(run.at("pr.diff"), "utf8"),
      decide: run.options.decide,
      runId: run.options.runId,
    });
    writeFileSync(
      run.at("selected_context_skills.json"),
      `${JSON.stringify({ skills: pick.skills }, null, 2)}\n`,
    );
    return {
      ...record(
        step,
        model,
        "",
        { ...emptyUsage(null), input: pick.inputTokens },
        undefined,
      ),
      engine_traces: pick.traces,
    };
  } catch (error) {
    return record(step, model, "", emptyUsage(null), undefined, {
      error: (error as Error).message,
      ...timedOut(run.signal, error),
    });
  }
}

function restoreTrustedSkills(run: Run) {
  return script(run, "restore_trusted_skills", {
    "repo-dir": ".",
    summary: run.at("pr_summary.json"),
  });
}

function skillFile(run: Run, skill: SkillEntry): string {
  return isAbsolute(skill.path)
    ? skill.path
    : resolve(run.checkout, skill.path);
}

// Each skill in the rules reader's index is cut into cards once: the card file
// is keyed by the hash of the cutter's prompt, which holds the skill's path and
// text, and a later run over the same artifact folder reuses it.
async function cutRuleCards(
  run: Run,
  skills: SkillEntry[],
): Promise<{ cards: Card[]; records: CardsRecord[] }> {
  mkdirSync(run.at("cards/raw"), { recursive: true });
  const sets = await mapLimit(
    skills,
    run.options.concurrency ?? 10,
    async (skill): Promise<[CardSet, CardsRecord]> => {
      const file = skillFile(run, skill);
      const text = readFileSync(file, "utf8");
      const key = cardsKey(skill, text);
      const rel = `cards/${key}.json`;
      const out = run.at(rel);
      const cached = existsSync(out);
      let set: CardSet;
      if (cached) {
        const stored = JSON.parse(readFileSync(out, "utf8")) as unknown;
        const errors = validateCardSet(stored, text);
        if (errors.length > 0)
          throw new InvalidCards(errors.map((e) => `${rel}: ${e}`));
        set = stored as CardSet;
      } else {
        const raw = run.at(`cards/raw/${key}.json`);
        rmSync(raw, { force: true });
        const step: StepRef = { kind: "cards", id: `cards-${skill.id}` };
        const rec = await modelStep(
          run,
          step,
          {
            text: cutterPrompt(
              skill,
              text,
              run.promptPath(`cards/raw/${key}.json`),
            ),
          },
          { skill_id: step.id, triggered_by: [] },
          { writes: [raw], cards: { skillPath: skill.path, skillFile: file } },
        );
        requireOk(rec);
        const cut = parseCutCards(readFileSync(raw, "utf8"), skill.path, text);
        set = cardSet(skill, cut, cardScope(skill, run.checkout), key, {
          run_id: run.options.runId,
          lens: step.id,
          model: rec.model,
          prompt_hash: rec.prompt_hash,
        });
        writeFileSync(out, `${JSON.stringify(set, null, 2)}\n`);
      }
      return [
        set,
        { skill_id: skill.id, file: rel, cards: set.cards.length, cached },
      ];
    },
  );
  return {
    cards: sets.flatMap(([set]) => set.cards),
    records: sets.map(([, rec]) => rec),
  };
}

// The PR files every lens reads, in the order today's lens prompt names them.
const CONTEXT_FILES = [
  "pr_summary.json",
  "reviewable_files.txt",
  "generated_files.txt",
  "changed_lines.json",
  "pr_trimmed.diff",
];

// How long the other lenses wait for the lead lens's first reply, which puts
// the shared prefix in the provider's cache, before they start anyway.
export const WARM_WAIT_MS = 180_000;

type Pyramid = {
  system: string;
  rules: string;
  options: PyramidOptions;
};

async function pyramidPrompt(
  run: Run,
  options: PyramidOptions,
): Promise<Pyramid> {
  const rules = await render(
    run,
    "lens-rules",
    ["--operation", "perform_reviews"],
    { ...run.vars, skill: STAND_IN_SKILL },
  );
  const context =
    options.inline_pr === false
      ? undefined
      : prContext(
          run.promptPath(""),
          CONTEXT_FILES.filter((name) => existsSync(run.at(name))).map(
            (name) => ({
              name,
              text: readFileSync(run.at(name), "utf8"),
            }),
          ),
        );
  return {
    system: lensSystemPrompt(run.systemPrompt, rules, context),
    rules,
    options,
  };
}

// Skill lenses share the pyramid prefix unless the variant keeps their skill
// on today's prompt; the breadth lens never does.
function sharesPyramid(
  pyramid: Pyramid | undefined,
  spec: LensSpec,
): pyramid is Pyramid {
  return (
    pyramid !== undefined &&
    spec.operation === "perform_reviews" &&
    spec.skill !== undefined &&
    !(pyramid.options.control_skills ?? []).includes(spec.skill.id)
  );
}

async function lensSource(
  run: Run,
  spec: LensSpec,
  pyramid: Pyramid | undefined,
): Promise<PromptSource> {
  const vars = spec.skill === undefined ? {} : { skill: spec.skill };
  if (!sharesPyramid(pyramid, spec) || spec.skill === undefined)
    return { operation: spec.operation, vars };
  const own = await render(
    run,
    `lens-${findingsStem(spec.lens.skill_id)}-own`,
    ["--operation", spec.operation],
    { ...run.vars, ...vars },
  );
  return {
    text: skillBrief(
      spec.skill,
      pyramid.rules,
      own,
      pyramid.options.hunks !== false,
    ),
    systemPrompt: pyramid.system,
  };
}

// The lenses one cache write serves: they share the pyramid prefix and run on
// the variant's lens model. A lens on another model has its own cache.
export function warmGroup<T extends { lens: { skill_id: string } }>(
  plan: T[],
  shares: (spec: T) => boolean,
  lensModel: string | undefined,
  steps: Record<string, { model: string }>,
): T[] {
  return plan.filter(
    (spec) =>
      shares(spec) &&
      (steps[spec.lens.skill_id]?.model ?? lensModel) === lensModel,
  );
}

function deferred(): { promise: Promise<void>; resolve: () => void } {
  let resolve = () => {};
  const promise = new Promise<void>((r) => (resolve = r));
  return { promise, resolve };
}

// Anthropic's usage-policy classifier refuses a small share of lens runs at
// random; a fresh run of the same lens usually goes through.
function refused(rec: StepRecord): boolean {
  return (
    rec.status === "failed" &&
    /request was blocked as it seems to violate/i.test(rec.error ?? "")
  );
}

async function runLenses(run: Run, plan: LensSpec[], skills: SkillEntry[]) {
  const findingsDir = join(run.artifactDir, "findings");
  mkdirSync(findingsDir, { recursive: true });
  const options = run.options.variant?.config.pyramid;
  const pyramid =
    options === undefined ? undefined : await pyramidPrompt(run, options);
  const variant = run.options.variant?.config;
  const warmed = warmGroup(
    plan,
    (spec) => sharesPyramid(pyramid, spec),
    variant?.kinds.lens?.model,
    variant?.steps ?? {},
  );
  // The lead lens goes first; the rest that share its prefix wait for its
  // first reply, so the prefix is written to the cache once, not per lens.
  // Lenses that do not wait go ahead of the ones that do, so a waiting lens
  // never holds a slot they could use.
  const [lead, ...waiters] = warmed;
  const ordered =
    lead === undefined
      ? plan
      : [lead, ...plan.filter((s) => !warmed.includes(s)), ...waiters];
  const warm = deferred();
  const records = await mapLimit(
    ordered,
    run.options.concurrency ?? 10,
    async (spec) => {
      const step: StepRef = { kind: "lens", id: spec.lens.skill_id };
      const launch = async (): Promise<StepRecord> => {
        const start = run.now();
        let source: PromptSource;
        try {
          source = await lensSource(run, spec, pyramid);
        } catch (error) {
          const failed = {
            ...record(step, "", "", emptyUsage(), undefined, {
              error: (error as Error).message,
              ...timedOut(run.signal, error),
            }),
            started_at_ms: start,
            duration_ms: msSince(run.now, start),
          };
          run.steps.push(failed);
          return failed;
        }
        if (waiters.includes(spec)) {
          let timer: NodeJS.Timeout | undefined;
          await Promise.race([
            warm.promise,
            new Promise((done) => (timer = setTimeout(done, WARM_WAIT_MS))),
          ]);
          clearTimeout(timer);
        }
        const first = await modelStep(
          run,
          step,
          source,
          spec.lens,
          undefined,
          spec === lead ? warm.resolve : undefined,
        );
        if (!refused(first)) return first;
        if (spec === lead) warm.resolve();
        const retry = await runModelStep(run, step, source, spec.lens);
        const rec: StepRecord = {
          ...retry,
          usage: addUsage(first.usage, retry.usage),
          started_at_ms: first.started_at_ms,
          duration_ms: first.duration_ms + retry.duration_ms,
          retried_after: first.error,
        };
        run.steps[run.steps.indexOf(first)] = rec;
        return rec;
      };
      const rec = await launch().finally(() => {
        if (spec === lead) warm.resolve();
      });
      const file = join(
        findingsDir,
        `${findingsStem(spec.lens.skill_id)}.json`,
      );
      if (rec.status === "failed") rmSync(file, { force: true });
      else if (spec.lens.sources !== undefined) {
        const raw = join(run.artifactDir, "readers", spec.lens.skill_id);
        mkdirSync(raw, { recursive: true });
        renameSync(file, join(raw, "findings.json"));
        splitReaderFindings(
          JSON.parse(readFileSync(join(raw, "findings.json"), "utf8")),
          skills,
          findingsDir,
        );
      }
      return rec;
    },
  );
  return records.filter((r) => r.status === "failed").map((r) => r.step);
}

function findingCount(path: string): number {
  return (JSON.parse(readFileSync(path, "utf8")) as { findings: unknown[] })
    .findings.length;
}

async function backHalf(run: Run): Promise<PoolResult[]> {
  const { at } = run;
  await script(run, "merge_findings", {
    "findings-dir": at("findings"),
    "diff-path": at("pr.diff"),
    "changed-lines-path": at("changed_lines.json"),
    "generated-files": at("generated_files.txt"),
    "review-sets": at("review_sets.json"),
    "surviving-out": at("graded/surviving_findings.json"),
    "filtered-out": at("graded/filtered_findings.json"),
  });
  await script(run, "collect_summaries", {
    "findings-dir": at("findings"),
    "summaries-out": at("summaries/summaries.json"),
  });
  const briefPools = run.options.pools ?? [];
  const pooled = partitionPools(run, briefPools);
  const pools = [await todayPool(run)];
  for (const pool of briefPools) {
    pools.push(
      await reviewBriefPool(run, pool, pooled.get(pool.subject) ?? []),
    );
  }
  foldPoolDecisions(run, pooled, pools.slice(1));
  await script(run, "compute_conflict_metrics", {
    "filtered-findings": at("conflict/filtered_findings.json"),
    "metrics-out": at("conflict/metrics.json"),
  });
  return pools;
}

// Today's back half as one pool with subject "all": dedup, grade and
// conflict resolution with today's prompts, and today's scripts between them.
async function todayPool(run: Run): Promise<PoolResult> {
  const { at } = run;
  if (findingCount(at("graded/surviving_findings.json")) === 0) {
    await passThrough(run, "dedup", "graded");
  } else {
    requireOk(
      await modelStep(
        run,
        { kind: "dedup", id: "apply_dedup_filter" },
        { operation: "apply_dedup_filter" },
        { skill_id: "apply_dedup_filter", triggered_by: [] },
        { writes: [at("dedup/decisions.json")] },
      ),
    );
    await applyDecisions(run, "dedup", "graded");
  }

  const { findings_to_grade } = (await script(run, "prepare_grading_inputs", {
    "surviving-findings": at("dedup/surviving_findings.json"),
  })) as { findings_to_grade: { idx: number }[] };
  mkdirSync(at("grading/verdicts"), { recursive: true });
  const grades = findings_to_grade.map(
    (finding) => () =>
      modelStep(
        run,
        { kind: "grade", id: `grade_finding-${finding.idx}` },
        { operation: "grade_finding", vars: { finding } },
        { skill_id: `grade_finding-${finding.idx}`, triggered_by: [] },
        { writes: [at(`grading/verdicts/${finding.idx}.json`)] },
      ),
  );
  const toVerify = verifyTargets(run, findings_to_grade);
  const verifies = toVerify.map(
    ({ finding }) =>
      () =>
        verifyStep(run, finding),
  );
  await mapLimit(
    [...grades, ...verifies],
    run.options.concurrency ?? 10,
    (step) => step(),
  );
  await script(run, "merge_grading_verdicts", {
    "surviving-findings": at("dedup/surviving_findings.json"),
    "filtered-findings": at("dedup/filtered_findings.json"),
    "verdicts-dir": at("grading/verdicts"),
    "surviving-out": at("grading/surviving_findings.json"),
    "filtered-out": at("grading/filtered_findings.json"),
  });
  if (run.options.variant?.config.verify !== undefined)
    run.verdicts = collectVerdicts(run, toVerify);

  if (findingCount(at("grading/surviving_findings.json")) === 0) {
    await passThrough(run, "conflict", "grading");
  } else {
    requireOk(
      await modelStep(
        run,
        { kind: "conflict", id: "resolve_conflicts" },
        { operation: "resolve_conflicts" },
        { skill_id: "resolve_conflicts", triggered_by: [] },
        { writes: [at("conflict/decisions.json")] },
      ),
    );
    await applyDecisions(run, "conflict", "grading", {
      "selected-skills": at("selected_skills_merged.json"),
    });
  }
  return poolResultFromFiles(
    "all",
    at("conflict/surviving_findings.json"),
    at("conflict/filtered_findings.json"),
  );
}

type GradingInput = { idx: number } & Record<string, unknown>;
type VerifyTarget = { finding: GradingInput; id: string; raised_by: string };

function verifyStepId(idx: number): string {
  return `verify_finding-${idx}`;
}

// The model whose lens raised a finding, from its findings file's trace. The
// back half may rewrite skill_id, so a finding with no readable trace is
// "unknown" and still verified: the verify step must never fail the review.
function raisedBy(run: Run, finding: StoredFinding): string {
  try {
    const file = run.at(`findings/${findingsStem(finding.skill_id)}.json`);
    const { engine_trace } = JSON.parse(readFileSync(file, "utf8")) as {
      engine_trace?: EngineTrace;
    };
    return typeof engine_trace?.model === "string"
      ? engine_trace.model
      : "unknown";
  } catch {
    return "unknown";
  }
}

function verifyTargets(run: Run, toGrade: GradingInput[]): VerifyTarget[] {
  const policy = run.options.variant?.config.verify;
  if (policy === undefined || toGrade.length === 0) return [];
  const surviving = readFindings(run.at("dedup/surviving_findings.json"));
  mkdirSync(run.at("verify/verdicts"), { recursive: true });
  return toGrade.flatMap((finding) => {
    const stored = surviving[finding.idx];
    if (stored === undefined) {
      throw new Error(`no dedup-surviving finding at idx ${finding.idx}`);
    }
    const model = raisedBy(run, stored);
    const provider = model.split("/")[0] as ProviderName;
    return policy.skip_raised_by.includes(provider)
      ? []
      : [{ finding, id: stored.id, raised_by: model }];
  });
}

// The grader's prompt and inputs, with the verdict written under verify/.
function verifyStep(run: Run, finding: GradingInput): Promise<StepRecord> {
  const id = verifyStepId(finding.idx);
  return modelStep(
    run,
    { kind: "verify", id },
    {
      operation: "grade_finding",
      vars: { finding },
      replace: [
        run.promptPath(`grading/verdicts/${finding.idx}.json`),
        run.promptPath(`verify/verdicts/${finding.idx}.json`),
      ],
    },
    { skill_id: id, triggered_by: [] },
    { writes: [run.at(`verify/verdicts/${finding.idx}.json`)] },
  );
}

function collectVerdicts(run: Run, targets: VerifyTarget[]): VerifyVerdict[] {
  const kept = new Set(
    readFindings(run.at("grading/surviving_findings.json")).map((f) => f.id),
  );
  const verdicts = targets.flatMap((target): VerifyVerdict[] => {
    const rec = run.steps.find(
      (s) => s.step === verifyStepId(target.finding.idx),
    );
    const path = run.at(`verify/verdicts/${target.finding.idx}.json`);
    if (rec?.status !== "ok" || !existsSync(path)) return [];
    let parsed: unknown;
    try {
      parsed = JSON.parse(readFileSync(path, "utf8"));
    } catch (error) {
      rec.status = "failed";
      rec.error = `${path}: not JSON: ${(error as Error).message}`;
      return [];
    }
    const verdict = (
      typeof parsed === "object" && parsed !== null ? parsed : {}
    ) as { accept?: unknown; grader_reason?: unknown };
    if (typeof verdict.accept !== "boolean") {
      rec.status = "failed";
      rec.error = `${path}: accept must be a boolean`;
      return [];
    }
    return [
      {
        finding: target.id,
        idx: target.finding.idx,
        raised_by: target.raised_by,
        grader: { keep: kept.has(target.id) },
        verifier: {
          keep: verdict.accept,
          model: rec.model,
          reason:
            typeof verdict.grader_reason === "string"
              ? verdict.grader_reason
              : "",
          engine_trace: {
            run_id: run.options.runId,
            lens: rec.step,
            model: rec.model,
            prompt_hash: rec.prompt_hash,
          },
        },
      },
    ];
  });
  mkdirSync(run.at("verify"), { recursive: true });
  writeFileSync(
    run.at("verify/verdicts.json"),
    `${JSON.stringify({ verdicts }, null, 2)}\n`,
  );
  return verdicts;
}

function passThrough(run: Run, stage: "dedup" | "conflict", from: string) {
  return script(
    run,
    "pass_through_empty_findings",
    {
      stage,
      "surviving-findings": run.at(`${from}/surviving_findings.json`),
      "filtered-findings": run.at(`${from}/filtered_findings.json`),
      "surviving-out": run.at(`${stage}/surviving_findings.json`),
      "filtered-out": run.at(`${stage}/filtered_findings.json`),
    },
    stage === "dedup" ? "skip_dedup_filter" : "skip_resolve_conflicts",
  );
}

// The model writes only <stage>/decisions.json; this script builds the
// stage's findings files from it, as write_dedup_findings and
// write_conflict_findings do in the orchestrator profile.
function applyDecisions(
  run: Run,
  stage: "dedup" | "conflict",
  from: string,
  extra: Record<string, string> = {},
) {
  return script(
    run,
    "apply_filter_decisions",
    {
      stage,
      "surviving-findings": run.at(`${from}/surviving_findings.json`),
      "filtered-findings": run.at(`${from}/filtered_findings.json`),
      decisions: run.at(`${stage}/decisions.json`),
      "surviving-out": run.at(`${stage}/surviving_findings.json`),
      "filtered-out": run.at(`${stage}/filtered_findings.json`),
      ...extra,
    },
    stage === "dedup" ? "write_dedup_findings" : "write_conflict_findings",
  );
}

type StoredFinding = Record<string, unknown> & { id: string; skill_id: string };

function readFindings(path: string): StoredFinding[] {
  return (
    JSON.parse(readFileSync(path, "utf8")) as { findings: StoredFinding[] }
  ).findings;
}

function writeFindings(path: string, findings: unknown[]): void {
  mkdirSync(dirname(path), { recursive: true });
  writeFileSync(path, `${JSON.stringify({ findings }, null, 2)}\n`);
}

// A brief pool takes the merged findings of the skills it lists; every other
// finding stays in graded/ for today's pool.
function partitionPools(
  run: Run,
  pools: BriefPool[],
): Map<string, StoredFinding[]> {
  const pooled = new Map<string, StoredFinding[]>();
  if (pools.length === 0) return pooled;
  const graded = join(run.artifactDir, "graded/surviving_findings.json");
  const rest: StoredFinding[] = [];
  for (const finding of readFindings(graded)) {
    const pool = pools.find((p) => p.skills.includes(finding.skill_id));
    if (pool === undefined) rest.push(finding);
    else
      pooled.set(pool.subject, [...(pooled.get(pool.subject) ?? []), finding]);
  }
  writeFindings(graded, rest);
  for (const pool of pools) {
    writeFindings(
      join(run.artifactDir, "pools", pool.subject, "findings.json"),
      (pooled.get(pool.subject) ?? []).map((f, idx) => ({ idx, ...f })),
    );
  }
  return pooled;
}

async function reviewBriefPool(
  run: Run,
  pool: BriefPool,
  findings: StoredFinding[],
): Promise<PoolResult> {
  if (findings.length === 0) {
    return {
      subject: pool.subject,
      outcome: "skipped",
      why: "No finding came from this pool's skills.",
      decisions: [],
    };
  }
  const out = join(run.artifactDir, "pools", pool.subject, "review.json");
  requireOk(
    await modelStep(
      run,
      { kind: "pool", id: `pool-${pool.subject}` },
      { text: briefPoolPrompt(pool, run.promptPath) },
      { skill_id: `pool-${pool.subject}`, triggered_by: [] },
      { writes: [out] },
    ),
  );
  return parsePoolReview(
    JSON.parse(readFileSync(out, "utf8")),
    pool.subject,
    findings,
  );
}

// Decisions from brief pools join today's conflict/ files, so the corpus
// scorer and the posting scripts see one surviving list and one filtered list.
function foldPoolDecisions(
  run: Run,
  pooled: Map<string, StoredFinding[]>,
  results: PoolResult[],
): void {
  if (results.length === 0) return;
  const surviving = join(run.artifactDir, "conflict/surviving_findings.json");
  const filtered = join(run.artifactDir, "conflict/filtered_findings.json");
  const kept = readFindings(surviving);
  const dropped = readFindings(filtered);
  for (const result of results) {
    const byId = new Map(
      (pooled.get(result.subject) ?? []).map((f) => [f.id, f]),
    );
    for (const d of result.decisions) {
      const finding = {
        ...byId.get(d.id),
        pool: result.subject,
        pool_reason: d.reason,
      };
      if (d.keep) kept.push(finding as StoredFinding);
      else
        dropped.push({
          ...finding,
          grading_outcome: "filtered_pool",
        } as StoredFinding);
    }
  }
  writeFindings(surviving, kept);
  writeFindings(filtered, dropped);
}

// A replay keeps the stored run's failed lenses, so it never approves a review
// whose lenses did not all run. With no stored run.json that is unknown, so the
// replay withholds approval.
export function storedFailedLenses(from: string): string[] {
  const path = join(from, "engine", "run.json");
  if (!existsSync(path)) return ["unknown: no stored engine/run.json"];
  const stored = JSON.parse(readFileSync(path, "utf8")) as {
    failed_lenses?: unknown;
  };
  if (
    !Array.isArray(stored.failed_lenses) ||
    !stored.failed_lenses.every((l) => typeof l === "string")
  )
    throw new Error(`${path}: failed_lenses must be a list of names`);
  return stored.failed_lenses;
}

function readJson(path: string): Record<string, unknown> {
  const value = JSON.parse(readFileSync(path, "utf8")) as unknown;
  if (typeof value !== "object" || value === null || Array.isArray(value)) {
    throw new Error(`${path} must hold a JSON object`);
  }
  return value as Record<string, unknown>;
}

function asPrMetadata(value: Record<string, unknown>, from: string) {
  for (const key of ["already_reviewed", "needs_reemission"]) {
    if (typeof value[key] !== "boolean") {
      throw new Error(`${from}: ${key} must be a boolean`);
    }
  }
  return value as PrMetadata;
}

function storedPrSummary(from: string): { head_sha: string } {
  const missing = [...PR_METADATA_FILES, PR_METADATA_SUMMARY].filter(
    (n) => !existsSync(join(from, n)),
  );
  if (missing.length > 0) {
    throw new Error(
      `${from} is not fetch_pr_metadata.py's output: missing ${missing.join(", ")}`,
    );
  }
  return prSummary(from);
}

function prSummary(dir: string): { head_sha: string } {
  const summary = readJson(join(dir, "pr_summary.json"));
  if (typeof summary.head_sha !== "string" || summary.head_sha === "") {
    throw new Error(`${dir}/pr_summary.json: head_sha must be a SHA`);
  }
  return summary as { head_sha: string };
}

// The lenses read the checkout, while approve_pr and the inline poster read
// pr_summary.json's head, so the two must be one commit.
function requireCheckoutAt(checkout: string, head: string, what: string) {
  const at = execFileSync("git", ["rev-parse", "HEAD"], {
    cwd: checkout,
    encoding: "utf8",
  }).trim();
  if (at !== head) {
    throw new Error(
      `the checkout is at ${at}, but ${what} is for head ${head}`,
    );
  }
}

// Today's PR-mode metadata: the diff since faire-review's last review, every
// existing comment, and whether this head was already reviewed. A mode that
// posts nothing has no GitHub token, so it reads a stored copy instead.
async function prMetadata(run: Run, pr: number): Promise<PrMetadata> {
  const { options, at } = run;
  // The artifact folder is fixed per PR, so an earlier run's copies would
  // otherwise mix into this run's.
  for (const name of PR_METADATA_STAGED)
    rmSync(at(name), { recursive: true, force: true });
  let meta: Record<string, unknown>;
  if (options.prMetadataFrom !== undefined) {
    for (const name of PR_METADATA_FILES) {
      cpSync(join(options.prMetadataFrom, name), at(name));
    }
    for (const name of PR_METADATA_STAGED) {
      const from = join(options.prMetadataFrom, name);
      if (existsSync(from)) cpSync(from, at(name), { recursive: true });
    }
    meta = readJson(join(options.prMetadataFrom, PR_METADATA_SUMMARY));
  } else {
    meta = await script(run, "fetch_pr_metadata", {
      repo: options.repo,
      "pr-number": String(pr),
      "diff-out": at("pr.diff"),
      "changed-files-out": at("changed_files.txt"),
      "changed-lines-out": at("changed_lines.json"),
      "summary-out": at("pr_summary.json"),
      "comments-out": at("pr_comments.json"),
      "prior-summaries-out": at("prior_summaries.json"),
      "review-base-files-out": at("review_base"),
      "pr-full-diff-out": at("pr_full.diff"),
      "pr-base-files-out": at("pr_base"),
      "stack-dedup": "on",
      // Only production and swarm fetch the PR themselves.
      "run-mode": options.mode as string,
    });
    // A push after checkout_pr moves the PR, not the checkout.
    requireCheckoutAt(
      run.checkout,
      prSummary(run.artifactDir).head_sha,
      "the fetched PR metadata",
    );
  }
  writeFileSync(at(PR_METADATA_SUMMARY), `${JSON.stringify(meta, null, 2)}\n`);
  return asPrMetadata(meta, PR_METADATA_SUMMARY);
}

// rebase_of_reviewed: an automatic run whose head is the newest reviewed
// commit replayed onto its base. Today's review makes no model call and posts
// nothing then, so the last decision stands.
function reviewState(meta: PrMetadata | undefined): ReviewState {
  if (meta?.rebase_of_reviewed === true && !meta.already_reviewed)
    return "rebase_of_reviewed";
  if (meta === undefined || !meta.already_reviewed) return "reviewed";
  return meta.needs_reemission ? "reemission" : "same_head";
}

// Today's check_unresolved_comments: a model step with today's prompt that
// writes the existing comments still blocking approval.
async function checkUnresolvedComments(run: Run): Promise<UnresolvedComment[]> {
  const out = run.at("comments/unresolved_comments.json");
  mkdirSync(dirname(out), { recursive: true });
  rmSync(out, { force: true });
  const rec = await modelStep(
    run,
    { kind: "comments", id: "check_unresolved_comments" },
    { operation: "check_unresolved_comments" },
    { skill_id: "check_unresolved_comments", triggered_by: [] },
    { writes: [out] },
  );
  requireOk(rec);
  const { comments } = readJson(out);
  if (!Array.isArray(comments)) {
    throw new Error(`${out} must hold {"comments": [...]}`);
  }
  rec.outputs = { unresolved_count: comments.length };
  return comments as UnresolvedComment[];
}

// Today's skip_check_unresolved_comments runs in place of the model step
// when no comment can block approval. A missing count still runs the model,
// as the profile's `| default(none)` does.
async function decideUnresolvedComments(
  run: Run,
  meta: PrMetadata | undefined,
): Promise<UnresolvedComment[]> {
  if (meta?.blocking_eligible_count !== 0) return checkUnresolvedComments(run);
  await script(
    run,
    "write_empty_unresolved_comments",
    {
      "pr-comments": run.at("pr_comments.json"),
      "unresolved-out": run.at("comments/unresolved_comments.json"),
    },
    "skip_check_unresolved_comments",
  );
  return [];
}

function stageStoredFindings(from: string, artifactDir: string): void {
  const missing = BACK_HALF_INPUTS.filter((n) => !existsSync(join(from, n)));
  if (missing.length > 0) {
    throw new Error(
      `${from} is not a stored review: missing ${missing.join(", ")}`,
    );
  }
  if (realpathSync.native(from) === artifactDir) {
    for (const dir of STAGE_DIRS)
      rmSync(join(artifactDir, dir), { recursive: true, force: true });
    return;
  }
  rmSync(artifactDir, { recursive: true, force: true });
  cpSync(from, artifactDir, {
    recursive: true,
    filter: (src) =>
      !STAGE_DIRS.some(
        (d) => src === join(from, d) || src.startsWith(join(from, d) + sep),
      ),
  });
}

// How long a failed review waits for the steps it is stopping, so their
// usage lands in run.json.
const SETTLE_MS = 10_000;

type Progress = {
  artifactDir?: string;
  startedAt: string;
  steps: StepRecord[];
  scriptSteps: ScriptStep[];
  picked: SkillEntry[];
  posting?: PostingReport;
  declared?: Record<string, string[]>;
  plannedLenses?: string[];
};

function checkTarget(options: ReviewOptions, mode: Mode): void {
  const sha = options.base !== undefined || options.head !== undefined;
  if (options.pr === undefined) {
    if (options.base === undefined || options.head === undefined) {
      throw new Error("pass a PR, or both base and head");
    }
    if (options.prMetadataFrom !== undefined) {
      throw new Error("prMetadataFrom needs a PR");
    }
    return;
  }
  if (!Number.isInteger(options.pr) || options.pr <= 0) {
    throw new Error(
      `the PR number must be a positive integer, not ${options.pr}`,
    );
  }
  if (sha) throw new Error("pass a PR or base and head, not both");
  if (options.findingsFrom !== undefined) {
    throw new Error("findingsFrom replays a stored SHA review; it takes no PR");
  }
  if (posts(mode) && options.prMetadataFrom !== undefined) {
    throw new Error(
      `--mode ${mode} fetches the PR itself; drop prMetadataFrom`,
    );
  }
  if (!posts(mode) && options.prMetadataFrom === undefined) {
    throw new Error(
      `${mode} mode has no GitHub token, so a PR review needs prMetadataFrom: a folder of fetch_pr_metadata.py's output`,
    );
  }
}

export async function runReview(options: ReviewOptions): Promise<ReviewResult> {
  const mode = checkPostingGuard({
    mode: options.mode ?? "shadow",
    allowPosting: options.allowPosting === true,
    pr: options.pr,
    env: options.env ?? process.env,
  });
  checkTarget(options, mode);
  if (options.lenses !== undefined && options.findingsFrom !== undefined) {
    throw new Error("pass at most one of lenses and findingsFrom");
  }
  const subjects = (options.pools ?? []).map((p) => p.subject);
  for (const subject of subjects) {
    if (!/^[a-z0-9][a-z0-9-]*$/.test(subject) || subject === "all") {
      throw new Error(
        `pool subject ${JSON.stringify(subject)} must be a slug other than "all"`,
      );
    }
  }
  if (new Set(subjects).size !== subjects.length) {
    throw new Error("pool subjects must be unique");
  }
  const now = options.now ?? Date.now;
  const controller = new AbortController();
  const progress: Progress = {
    startedAt: timestamp(now),
    steps: [],
    scriptSteps: [],
    picked: [],
  };
  let timer: NodeJS.Timeout | undefined;
  const deadline = new Promise<never>((_, reject) => {
    const ms = options.reviewTimeoutMs;
    if (ms === undefined) return;
    timer = setTimeout(() => {
      const error = new ReviewTimedOut(ms);
      controller.abort(error);
      reject(error);
    }, ms);
  });
  const review = reviewWithin(options, mode, controller.signal, progress);
  try {
    return await Promise.race([review, deadline]);
  } catch (error) {
    controller.abort(error);
    await Promise.race([
      review.catch(() => undefined),
      new Promise((done) => setTimeout(done, SETTLE_MS).unref()),
    ]);
    const recordDir = progress.artifactDir ?? earlyFailureDir(options);
    if (recordDir !== undefined) {
      const failed: FailedRun = {
        ...variantRecord(options),
        run_id: options.runId,
        status: "failed",
        mode,
        started_at: progress.startedAt,
        finished_at: timestamp(now),
        error: (error as Error).message,
        steps: progress.steps,
        script_steps: progress.scriptSteps,
        cost: runCost(progress.steps),
      };
      saveOperations(recordDir, failed, options, progress, {
        timedOut: error instanceof ReviewTimedOut,
      });
      writeRunRecord(recordDir, failed);
    }
    throw error;
  } finally {
    clearTimeout(timer);
  }
}

// A run that fails before it knows its target folder still leaves a failed
// run.json for the launcher, in a folder of its own under the given artifact
// root. The name has no underscore, so no <repo>_<target_id> folder can match
// it. With no artifact root, or a root inside the checkout, nothing is written.
function earlyFailureDir(options: ReviewOptions): string | undefined {
  if (options.artifactRoot === undefined) return undefined;
  const real = (path: string) => {
    try {
      return realpathSync.native(path);
    } catch {
      return resolve(path);
    }
  };
  const dir = join(
    real(options.artifactRoot),
    `failed-${options.runId.replace(/[^A-Za-z0-9.-]/g, "-")}`,
  );
  if (isWithin(dir, real(options.checkout))) return undefined;
  rmSync(join(dir, "engine"), { recursive: true, force: true });
  return dir;
}

function variantRecord(options: ReviewOptions): VariantRecord {
  return options.variant === undefined
    ? {}
    : { variant: options.variant.name, variant_config: options.variant.config };
}

// Without them, operations.json carries no script output at all: a script's
// full stdout can hold PR content production never sends.
async function declaredOutputs(
  python: Python,
  checkout: string,
  signal: AbortSignal,
  env: Env,
): Promise<Record<string, string[]> | undefined> {
  try {
    return JSON.parse(
      await runPython(python, DECLARED_OUTPUTS, [], checkout, signal, env),
    ) as Record<string, string[]>;
  } catch (error) {
    console.error(
      `review-engine: could not read the orchestrator's declared outputs; operations.json will carry no script output: ${(error as Error).message}`,
    );
    return undefined;
  }
}

// Telemetry must not change the review's outcome, so a failure to write it
// is only logged.
function saveOperations(
  artifactDir: string,
  record: ReviewResult | FailedRun,
  options: ReviewOptions,
  progress: Progress,
  extra: { timedOut?: boolean } = {},
): void {
  try {
    writeOperationsFiles(
      artifactDir,
      operationsFiles(record, {
        target: options.pr === undefined ? "sha" : "pr",
        picked: progress.picked,
        posting: progress.posting,
        declared: progress.declared,
        plannedLenses: progress.plannedLenses,
        ...extra,
      }),
    );
  } catch (error) {
    console.error(
      `review-engine: could not write engine/operations.json: ${(error as Error).message}`,
    );
  }
}

function writeRunRecord(artifactDir: string, record: ReviewResult | FailedRun) {
  mkdirSync(join(artifactDir, "engine"), { recursive: true });
  writeFileSync(
    join(artifactDir, "engine", "run.json"),
    `${JSON.stringify(record, null, 2)}\n`,
  );
}

async function reviewWithin(
  options: ReviewOptions,
  mode: Mode,
  signal: AbortSignal,
  progress: Progress,
): Promise<ReviewResult> {
  const checkout = realpathSync.native(options.checkout);
  const python = options.python ?? DEFAULT_PYTHON;
  const now = options.now ?? Date.now;
  const env = scriptEnv(mode, options.env ?? process.env);
  const jobRoot =
    options.jobRoot ?? mkdtempSync(join(tmpdir(), "review-engine-job-"));
  mkdirSync(jobRoot, { recursive: true });

  progress.declared = await declaredOutputs(python, checkout, signal, env);
  const { scriptSteps } = progress;
  const bare = { python, checkout, signal, env, scriptSteps, now };
  const pr = options.pr;
  const { target_id } = (await script(
    bare,
    "resolve_target_id",
    pr === undefined
      ? {
          "commit-sha": options.head as string,
          "base-sha": options.base as string,
        }
      : { "pr-number": String(pr) },
  )) as { target_id: string };
  if (pr === undefined) {
    await script(bare, "checkout_sha", {
      "commit-sha": options.head as string,
      "base-sha": options.base as string,
    });
  } else if (options.prMetadataFrom !== undefined) {
    // pr_summary.json's base_sha is the base branch tip, which need not be an
    // ancestor of head, so checkout_sha.py cannot check this pair out. The
    // launcher has the PR head checked out already; confirm it is this one.
    requireCheckoutAt(
      checkout,
      storedPrSummary(options.prMetadataFrom).head_sha,
      "the stored PR metadata",
    );
  } else {
    await script(bare, "checkout_pr", {
      repo: options.repo,
      "pr-number": String(pr),
    });
  }

  const relDir = join(
    ".stored_answers",
    "code-review-orchestrator",
    `${options.repo}_${target_id}`,
  );
  const artifactRoot =
    options.artifactRoot ??
    mkdtempSync(join(tmpdir(), "review-engine-artifacts-"));
  const unresolved = join(artifactRoot, `${options.repo}_${target_id}`);
  mkdirSync(unresolved, { recursive: true });
  const artifactDir = realpathSync.native(unresolved);
  if (isWithin(artifactDir, checkout)) {
    throw new Error(
      `the artifact folder ${artifactDir} is inside the checkout`,
    );
  }
  // Before anything can fail into this folder, so no earlier run's records
  // survive beside this one's.
  rmSync(join(artifactDir, "engine"), { recursive: true, force: true });

  const run: Run = {
    options,
    env,
    checkout,
    artifactDir,
    alias: relDir,
    at: (name) => join(artifactDir, name),
    promptPath: (name) => join(relDir, name),
    vars: {},
    systemPrompt: "",
    python,
    jobRoot,
    steps: progress.steps,
    scriptSteps,
    picked: progress.picked,
    now,
    signal,
  };
  progress.artifactDir = artifactDir;

  const checkoutCopy = join(checkout, relDir);
  removeCheckoutCopy(checkout, checkoutCopy);
  if (options.findingsFrom !== undefined) {
    stageStoredFindings(options.findingsFrom, artifactDir);
  } else {
    for (const dir of [...STAGE_DIRS, "findings", "readers"])
      rmSync(join(artifactDir, dir), { recursive: true, force: true });
  }
  const meta = pr === undefined ? undefined : await prMetadata(run, pr);
  run.vars = {
    mode,
    repo: options.repo,
    resolve_target_id: { target_id },
    ...(pr === undefined
      ? { commit_sha: options.head, base_sha: options.base }
      : {
          pr_number: pr,
          commit_sha: null,
          base_sha: null,
          fetch_pr_metadata: meta,
        }),
  };
  run.systemPrompt = await render(run, "system", ["--system-prompt"], run.vars);

  const state = reviewState(meta);
  let failedLenses: string[] = [];
  let ruleCards: CardsRecord[] | undefined;
  let pools: PoolResult[] = [];
  if (state === "reviewed") {
    if (options.findingsFrom !== undefined) {
      failedLenses = storedFailedLenses(options.findingsFrom);
      await restoreTrustedSkills(run);
    } else {
      const skills = await frontHalf(run);
      let rules: RuleCards | undefined;
      if (options.variant?.config.rule_cards === true) {
        const cut = await cutRuleCards(run, rulesSkills(skills));
        ruleCards = cut.records;
        rules = {
          cards: cut.cards,
          changedFiles: readFileSync(run.at("reviewable_files.txt"), "utf8")
            .split("\n")
            .filter((l) => l !== ""),
        };
      }
      const plan = lensPlan(
        options.plan ?? "per-skill",
        skills,
        checkout,
        join(artifactDir, "readers"),
        rules,
      );
      progress.plannedLenses = plan.map((spec) => spec.lens.skill_id);
      failedLenses = await runLenses(run, plan, skills);
    }
    signal.throwIfAborted();
    pools = await backHalf(run);
  } else if (state === "same_head") {
    // No new commits, so no new findings: approval is retaken against the
    // current comments only.
    await script(run, "synthesize_same_head_findings", {
      "pr-summary": run.at("pr_summary.json"),
      "surviving-out": run.at("conflict/surviving_findings.json"),
      "filtered-out": run.at("conflict/filtered_findings.json"),
    });
  }
  signal.throwIfAborted();
  const unresolvedComments =
    pr === undefined || state === "reemission" || state === "rebase_of_reviewed"
      ? undefined
      : await decideUnresolvedComments(run, meta);
  signal.throwIfAborted();

  const result: ReviewResult = {
    ...variantRecord(options),
    run_id: options.runId,
    status: "ok",
    mode,
    started_at: progress.startedAt,
    finished_at: timestamp(now),
    ...(pr === undefined ? {} : { pr }),
    review_state: state,
    artifact_dir: artifactDir,
    checkout_copy: checkoutCopy,
    plan:
      state !== "reviewed"
        ? "none"
        : options.findingsFrom === undefined
          ? (options.plan ?? "per-skill")
          : "back-half",
    ...(ruleCards === undefined ? {} : { rule_cards: ruleCards }),
    failed_lenses: failedLenses,
    steps: run.steps,
    script_steps: scriptSteps,
    pools,
    ...(unresolvedComments === undefined
      ? {}
      : { unresolved_comments: unresolvedComments }),
    approval:
      state === "reemission"
        ? {
            approve: false,
            reasons: [
              "this head was reviewed before a newer one; today's re-emission reposts that review",
            ],
          }
        : state === "rebase_of_reviewed"
          ? {
              approve: false,
              reasons: [
                "this head replays the newest reviewed commit; the last decision stands",
              ],
            }
          : approval(pools, failedLenses, unresolvedComments),
    cost: runCost(run.steps),
    ...(run.verdicts === undefined ? {} : { verdicts: run.verdicts }),
  };
  if (pr !== undefined) {
    const ctx: PostingContext = {
      mode,
      state,
      repo: options.repo,
      pr,
      runId: options.runId,
      failedSkills: failedLenses.filter((id) => id !== BREADTH_ID).length,
      findingTypeBadges: options.findingTypeBadges ?? true,
      apiBaseUrl: options.apiBaseUrl,
      at: run.at,
    };
    progress.posting = postingReport(ctx);
    result.posting = await runPosting(
      ctx,
      { python, cwd: checkout, signal, env, now },
      progress.posting,
    );
    result.finished_at = timestamp(now);
  }
  saveOperations(artifactDir, result, options, progress);
  writeRunRecord(artifactDir, result);
  copyIntoCheckout(artifactDir, checkout, checkoutCopy);
  if (options.artifactsOut !== undefined) {
    cpSync(artifactDir, options.artifactsOut, { recursive: true });
  }
  return result;
}
