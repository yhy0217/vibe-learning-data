import { randomUUID } from "node:crypto";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { parseArgs } from "node:util";
import { chooseModels, parseThinking } from "./models.ts";
import { PLAN_NAMES, type PlanName, type SkillEntry } from "./plan.ts";
import { PostingRefused } from "./posting.ts";
import type { BriefPool } from "./pool.ts";
import { runReview } from "./review.ts";
import { decisionClientFor, skillPickerFlag } from "./skill-picking.ts";
import {
  DEFAULT_VARIANT,
  VARIANT_NAMES,
  isVariantName,
  resolveVariant,
  variantModels,
} from "./variants.ts";

const USAGE = `Usage: node src/cli.ts --checkout DIR --repo NAME
         (--base SHA --head SHA | --pr N [--pr-metadata-from DIR])
         [--lenses FILE | --findings-from DIR] --pi-bin PATH --skills-root DIR
         [--artifact-root DIR] [--artifacts DIR] [--plan per-skill|readers|readers4]
         [--mode shadow|local|production|swarm] [--allow-posting] [--variant NAME]
         [--no-finding-type-badges] [--api-base-url URL]
         [--concurrency N] [--run-id ID] [--lens-model M] [--back-model M]
         [--lens-thinking LEVEL] [--back-thinking LEVEL]
         [--pools FILE] [--lens-timeout SECONDS] [--review-timeout SECONDS]

--pr             review a PR as today's PR mode does: the diff since faire-review's
                 last review, today's same-head and re-emission checks, and
                 check_unresolved_comments before approval
--mode           shadow (the default) and local post nothing: every step that
                 would post is written to engine/posting.json instead, and the
                 engine refuses to start if it can see a GitHub token.
                 production and swarm run today's posting scripts, and need
                 --pr, --allow-posting and GH_TOKEN. No mode posts operation
                 telemetry: every run writes it to engine/operations.json for
                 the launcher to post
--pr-metadata-from
                 a mode that posts nothing has no token to fetch the PR, so it
                 reads this folder: fetch_pr_metadata.py's output files plus its
                 stdout as fetch_pr_metadata.json

With neither --lenses nor --findings-from, skills are picked as today: trigger
discovery, then gemini-decision-1 over the skill catalog (GEMINI_API_KEY), or
today's Haiku picker when FAIRE_REVIEW_SKILL_PICKER=haiku.

--lenses         skills to run: a JSON list, or a selected_skills_merged.json
--findings-from  a stored artifact folder; runs only the back half, with no lens calls
--artifact-root  where steps write the artifact tree (default: a new temp folder);
                 never inside the checkout. The finished tree is then copied to
                 <checkout>/.stored_answers/code-review-orchestrator/<repo>_<target>
--artifacts      also copy the finished artifact tree here
--variant        a named review design that sets the plan, and the model and
                 thinking per step: ${VARIANT_NAMES.join(", ")}
                 (default ${DEFAULT_VARIANT}). --plan, --lens-model, --back-model,
                 --lens-thinking and --back-thinking still win over it.
                 readers-cards also cuts the rules reader's skills into rule
                 cards (back-half model, low thinking) and indexes those instead.
                 pyramid-terra-logic-breadth-bash also gives lenses a sandboxed
                 Bash tool (read-only checkout, no network; needs unshare).
--plan readers   the logic skill and the breadth pass, then a tests reader and
                 a rules reader over the other skills, instead of one lens per skill
--plan readers4  the four question readers: breaks users or data (twice), tests
                 and rules
--pools          JSON list of {subject, skills, brief}: findings from those skills
                 go to a pool reviewed against the brief (a markdown file) instead
                 of today's back half
--lens-model     model for every lens step, as provider/model
--back-model     model for the back half (dedup, grading, conflicts, pools)
--lens-thinking  pi --thinking for lens steps: off, minimal, low, medium, high,
                 xhigh or max
--back-thinking  the same for every other step but verify
--lens-timeout   a lens still running after this fails, and approval is withheld
--review-timeout the whole review fails after this; engine/run.json records it`;

function lensList(parsed: unknown): SkillEntry[] {
  const list = Array.isArray(parsed)
    ? parsed
    : (parsed as { merged_skills?: unknown } | null)?.merged_skills;
  if (!Array.isArray(list))
    throw new Error(
      "--lenses must be a JSON list of skills or a selected_skills_merged.json",
    );
  return list as SkillEntry[];
}

const { values } = parseArgs({
  options: {
    checkout: { type: "string" },
    repo: { type: "string" },
    base: { type: "string" },
    head: { type: "string" },
    pr: { type: "string" },
    "pr-metadata-from": { type: "string" },
    "allow-posting": { type: "boolean" },
    "no-finding-type-badges": { type: "boolean" },
    "api-base-url": { type: "string" },
    lenses: { type: "string" },
    "findings-from": { type: "string" },
    pools: { type: "string" },
    artifacts: { type: "string" },
    "artifact-root": { type: "string" },
    plan: { type: "string" },
    variant: { type: "string", default: DEFAULT_VARIANT },
    mode: { type: "string", default: "shadow" },
    concurrency: { type: "string", default: "10" },
    "run-id": { type: "string" },
    "pi-bin": { type: "string" },
    "skills-root": { type: "string" },
    "lens-model": { type: "string" },
    "back-model": { type: "string" },
    "lens-thinking": { type: "string" },
    "back-thinking": { type: "string" },
    "lens-timeout": { type: "string" },
    "review-timeout": { type: "string" },
    help: { type: "boolean" },
  },
});

function required(name: keyof typeof values): string {
  const value = values[name];
  if (typeof value !== "string" || value === "") {
    console.error(`--${name} is required\n\n${USAGE}`);
    process.exit(2);
  }
  return value;
}

if (values.help) {
  console.log(USAGE);
  process.exit(0);
}
const variantName = values.variant as string;
if (!isVariantName(variantName)) {
  console.error(
    `unknown --variant ${JSON.stringify(variantName)}; variants: ${VARIANT_NAMES.join(", ")}`,
  );
  process.exit(2);
}
if (
  values.plan !== undefined &&
  !PLAN_NAMES.includes(values.plan as PlanName)
) {
  console.error(`--plan must be ${PLAN_NAMES.join(", ")}\n\n${USAGE}`);
  process.exit(2);
}

function seconds(name: "lens-timeout" | "review-timeout"): number | undefined {
  const value = values[name];
  if (value === undefined) return undefined;
  const n = Number(value);
  if (!Number.isFinite(n) || n <= 0) {
    console.error(`--${name} must be a positive number of seconds\n\n${USAGE}`);
    process.exit(2);
  }
  return n * 1000;
}

function parseThinkingFlag(flag: string, value: string | undefined) {
  if (value === undefined) return undefined;
  try {
    return parseThinking(flag, value);
  } catch (error) {
    console.error(`${(error as Error).message}\n\n${USAGE}`);
    process.exit(2);
  }
}

const picking =
  values.lenses === undefined && values["findings-from"] === undefined;
const skillPicker = skillPickerFlag(process.env.FAIRE_REVIEW_SKILL_PICKER);

let pr: number | undefined;
if (values.pr !== undefined) {
  pr = Number(values.pr);
  if (!Number.isInteger(pr) || pr <= 0) {
    console.error(`--pr must be a PR number\n\n${USAGE}`);
    process.exit(2);
  }
} else {
  required("base");
  required("head");
}

function refuse(error: unknown): never {
  if (error instanceof PostingRefused) {
    console.error(`${error.message}\n\n${USAGE}`);
    process.exit(2);
  }
  throw error;
}

const lensThinking = parseThinkingFlag(
  "--lens-thinking",
  values["lens-thinking"],
);
const backThinking = parseThinkingFlag(
  "--back-thinking",
  values["back-thinking"],
);
const variantConfig = resolveVariant(variantName, {
  plan: values.plan as PlanName | undefined,
  lensModel: values["lens-model"],
  backModel: values["back-model"],
  lensThinking,
  backThinking,
});
const decide = decisionClientFor(picking, skillPicker, process.env);

const result = await runReview({
  checkout: required("checkout"),
  repo: required("repo"),
  base: values.base,
  head: values.head,
  pr,
  prMetadataFrom: values["pr-metadata-from"],
  allowPosting: values["allow-posting"] === true,
  findingTypeBadges: values["no-finding-type-badges"] !== true,
  apiBaseUrl: values["api-base-url"],
  lenses:
    values.lenses === undefined
      ? undefined
      : lensList(JSON.parse(readFileSync(values.lenses, "utf8"))),
  findingsFrom: values["findings-from"],
  pools:
    values.pools === undefined
      ? undefined
      : (JSON.parse(readFileSync(values.pools, "utf8")) as BriefPool[]).map(
          (p) => ({
            ...p,
            brief: readFileSync(
              resolve(dirname(values.pools as string), p.brief),
              "utf8",
            ),
          }),
        ),
  artifactRoot: values["artifact-root"],
  artifactsOut: values.artifacts,
  plan: variantConfig.plan,
  mode: values.mode,
  piBin: required("pi-bin"),
  skillsRoot: required("skills-root"),
  chooseModel: chooseModels(process.env, variantModels(variantConfig)),
  variant: { name: variantName, config: variantConfig },
  concurrency: Number.parseInt(values.concurrency as string, 10),
  runId: values["run-id"] ?? randomUUID(),
  skillPicker,
  decide,
  lensTimeoutMs: seconds("lens-timeout"),
  reviewTimeoutMs: seconds("review-timeout"),
}).catch(refuse);
console.log(
  JSON.stringify(
    {
      variant: variantName,
      mode: result.mode,
      review_state: result.review_state,
      artifact_dir: result.artifact_dir,
      checkout_copy: result.checkout_copy,
      failed_lenses: result.failed_lenses,
      pools: result.pools.map((p) => ({
        subject: p.subject,
        outcome: p.outcome,
        why: p.why,
      })),
      approval: result.approval,
      posting: result.posting?.steps.map((s) => ({
        op: s.op,
        outcome: s.outcome,
      })),
      cost: result.cost,
    },
    null,
    2,
  ),
);
