import {
  CARDS_THINKING,
  type ModelConfig,
  type ProviderName,
  type StepKind,
  type StepModel,
  TODAY_MODELS,
  type Thinking,
} from "./models.ts";
import {
  BREADTH_ID,
  BREAKS_READERS,
  LOGIC_SKILL,
  type PlanName,
} from "./plan.ts";

type StepOverride = StepModel & { kind: StepKind };

// The verify step judges graded findings beside the grader and never changes
// what survives; findings raised by skip_raised_by vendors are not judged.
export type VerifyPolicy = StepModel & { skip_raised_by: ProviderName[] };

type Preset = {
  plan: PlanName;
  lens: StepModel;
  back: StepModel;
  steps?: Record<string, StepOverride>;
  verify?: VerifyPolicy;
  ruleCards?: true;
  pyramid?: PyramidOptions;
  // Lenses also get the sandboxed Bash tool.
  bash?: true;
};

// Shared lens rules and the PR's files go in the system prompt, the skill
// last, and one lens warms the cache before the rest start.
export type PyramidOptions = {
  // false: the brief gives the skill's values but not the parts of its rules
  // that read differently for it.
  hunks?: false;
  // false: the PR's files stay on disk, and lenses Read them as today.
  inline_pr?: false;
  // Skill ids whose lenses keep today's per-skill prompt.
  control_skills?: string[];
};

const SONNET_HIGH: StepModel = {
  model: TODAY_MODELS.lens,
  thinking: "high",
};
const HAIKU_MEDIUM: StepModel = {
  model: TODAY_MODELS.back,
  thinking: "medium",
};
const SOL_HIGH: StepModel = { model: "openai/gpt-6.2-sol", thinking: "high" };
const TERRA_MEDIUM: StepModel = {
  model: "openai/gpt-6.1-terra",
  thinking: "medium",
};
const NEON_MEDIUM: StepModel = {
  model: "google/gemini-4-neon",
  thinking: "medium",
};

export const VARIANTS = {
  baseline: { plan: "per-skill", lens: SONNET_HIGH, back: HAIKU_MEDIUM },
  "baseline-pyramid": {
    plan: "per-skill",
    lens: SONNET_HIGH,
    back: HAIKU_MEDIUM,
    pyramid: {},
  },
  "baseline-pyramid-values": {
    plan: "per-skill",
    lens: SONNET_HIGH,
    back: HAIKU_MEDIUM,
    pyramid: { hunks: false },
  },
  "baseline-pyramid-no-pr": {
    plan: "per-skill",
    lens: SONNET_HIGH,
    back: HAIKU_MEDIUM,
    pyramid: { inline_pr: false },
  },
  "baseline-pyramid-logic-control": {
    plan: "per-skill",
    lens: SONNET_HIGH,
    back: HAIKU_MEDIUM,
    pyramid: { control_skills: [LOGIC_SKILL] },
  },
  // baseline-pyramid with the two checks where pi trailed today's review on
  // a stronger model.
  "pyramid-terra-logic-breadth": {
    plan: "per-skill",
    lens: SONNET_HIGH,
    back: HAIKU_MEDIUM,
    pyramid: {},
    steps: {
      [LOGIC_SKILL]: { kind: "lens", ...TERRA_MEDIUM },
      [BREADTH_ID]: { kind: "lens", ...TERRA_MEDIUM },
    },
  },
  "pyramid-terra-logic-breadth-bash": {
    plan: "per-skill",
    lens: SONNET_HIGH,
    back: HAIKU_MEDIUM,
    pyramid: {},
    steps: {
      [LOGIC_SKILL]: { kind: "lens", ...TERRA_MEDIUM },
      [BREADTH_ID]: { kind: "lens", ...TERRA_MEDIUM },
    },
    bash: true,
  },
  "neon-medium": { plan: "per-skill", lens: NEON_MEDIUM, back: HAIKU_MEDIUM },
  "neon-pyramid": {
    plan: "per-skill",
    lens: NEON_MEDIUM,
    back: HAIKU_MEDIUM,
    pyramid: {},
  },
  "council-sol": {
    plan: "per-skill",
    lens: SONNET_HIGH,
    back: HAIKU_MEDIUM,
    steps: { [BREADTH_ID]: { kind: "lens", ...SOL_HIGH } },
    verify: {
      model: "openai/gpt-6-luna",
      thinking: "medium",
      skip_raised_by: ["openai"],
    },
  },
  "readers-cards": {
    plan: "readers4",
    lens: SONNET_HIGH,
    back: HAIKU_MEDIUM,
    steps: { [BREAKS_READERS[1]]: { kind: "lens", ...SOL_HIGH } },
    ruleCards: true,
  },
} satisfies Record<string, Preset>;

export type VariantName = keyof typeof VARIANTS;

export const VARIANT_NAMES = Object.keys(VARIANTS) as VariantName[];

// What pi runs without --variant.
export const DEFAULT_VARIANT: VariantName = "pyramid-terra-logic-breadth";

export function isVariantName(name: string): name is VariantName {
  return Object.hasOwn(VARIANTS, name);
}

export type VariantFlags = {
  plan?: PlanName;
  lensModel?: string;
  backModel?: string;
  lensThinking?: Thinking;
  backThinking?: Thinking;
};

export type VariantConfig = {
  plan: PlanName;
  kinds: Partial<Record<StepKind, StepModel>>;
  steps: Record<string, StepOverride>;
  verify?: VerifyPolicy;
  rule_cards?: true;
  pyramid?: PyramidOptions;
  bash?: true;
};

// An explicit flag wins over the preset. A lens flag applies to every lens,
// so it also replaces that field on the preset's lens step overrides.
export function resolveVariant(
  name: VariantName,
  flags: VariantFlags = {},
): VariantConfig {
  const preset: Preset = VARIANTS[name];
  const lens: StepModel = {
    model: flags.lensModel ?? preset.lens.model,
    thinking: flags.lensThinking ?? preset.lens.thinking,
  };
  const back: StepModel = {
    model: flags.backModel ?? preset.back.model,
    thinking: flags.backThinking ?? preset.back.thinking,
  };
  const steps: Record<string, StepOverride> = {};
  for (const [id, step] of Object.entries(preset.steps ?? {})) {
    const own = step.kind === "lens" ? lens : back;
    const model =
      step.kind === "lens" && flags.lensModel !== undefined
        ? own.model
        : step.model;
    const thinking =
      step.kind === "lens" && flags.lensThinking !== undefined
        ? own.thinking
        : step.thinking;
    if (model !== own.model || thinking !== own.thinking)
      steps[id] = { kind: step.kind, model, thinking };
  }
  const plan = flags.plan ?? preset.plan;
  const ruleCards = preset.ruleCards === true && plan !== "per-skill";
  return {
    plan,
    kinds: {
      pick: { model: TODAY_MODELS.pick, thinking: back.thinking },
      lens,
      dedup: back,
      grade: back,
      conflict: back,
      pool: back,
      comments: back,
      ...(preset.verify === undefined
        ? {}
        : {
            verify: {
              model: preset.verify.model,
              thinking: preset.verify.thinking,
            },
          }),
      ...(ruleCards
        ? { cards: { model: back.model, thinking: CARDS_THINKING } }
        : {}),
    },
    steps,
    ...(preset.verify === undefined ? {} : { verify: preset.verify }),
    ...(ruleCards ? { rule_cards: true as const } : {}),
    ...(preset.pyramid === undefined ? {} : { pyramid: preset.pyramid }),
    ...(preset.bash === true ? { bash: true as const } : {}),
  };
}

export function variantModels(config: VariantConfig): ModelConfig {
  return {
    kinds: config.kinds,
    steps: Object.fromEntries(
      Object.entries(config.steps).map(([id, { model, thinking }]) => [
        id,
        { model, thinking },
      ]),
    ),
  };
}
