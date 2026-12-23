export type ProviderName = "anthropic" | "openai" | "google" | "faux";

export const PROVIDER_KEYS = {
  anthropic: "ANTHROPIC_API_KEY",
  openai: "OPENAI_API_KEY",
  google: "GEMINI_API_KEY",
} as const;

const MODELS: Record<ProviderName, readonly string[]> = {
  anthropic: [
    "claude-opus-5-5",
    "claude-opus-5",
    "claude-sonnet-5-5",
    "claude-sonnet-5",
    "claude-haiku-5-5",
    "claude-haiku-4-5",
  ],
  openai: [
    "gpt-6.2-sol",
    "gpt-6.1-sol",
    "gpt-6-sol",
    "gpt-6.1-terra",
    "gpt-6-luna",
  ],
  google: [
    "gemini-4-neon",
    "gemini-4-hydrogen",
    "gemini-4-argon",
    "gemini-4-carbon",
  ],
  faux: ["faux-1"],
};

export const REGISTERED_MODELS: readonly string[] = Object.entries(MODELS)
  .filter(([provider]) => provider !== "faux")
  .flatMap(([provider, ids]) => ids.map((id) => `${provider}/${id}`));

export class ModelError extends Error {
  constructor(message: string) {
    super(message);
    this.name = "ModelError";
  }
}

export type ModelRef = { provider: ProviderName; model: string; ref: string };

function isProvider(name: string): name is ProviderName {
  return Object.hasOwn(MODELS, name);
}

export function parseModelRef(ref: string): ModelRef {
  const slash = ref.indexOf("/");
  if (slash <= 0 || slash === ref.length - 1) {
    throw new ModelError(`model ${JSON.stringify(ref)} must be provider/model`);
  }
  const provider = ref.slice(0, slash);
  const model = ref.slice(slash + 1);
  if (!isProvider(provider)) {
    throw new ModelError(
      `unknown provider ${JSON.stringify(provider)} in ${JSON.stringify(ref)}`,
    );
  }
  if (!MODELS[provider].includes(model)) {
    throw new ModelError(
      `unknown ${provider} model ${JSON.stringify(model)}; registered: ${MODELS[provider].join(", ")}`,
    );
  }
  return { provider, model, ref };
}

function keyName(provider: ProviderName): string | undefined {
  return provider === "faux" ? undefined : PROVIDER_KEYS[provider];
}

type Source = Record<string, string | undefined>;

export function providerEnv(
  ref: string,
  source: Source = process.env,
): Record<string, string> {
  const name = keyName(parseModelRef(ref).provider);
  if (name === undefined) return {};
  const value = source[name];
  if (value === undefined || value === "") {
    throw new ModelError(`${name} is not set; ${ref} needs it`);
  }
  return { [name]: value };
}

const CREDENTIAL_NAME = /KEY|TOKEN|SECRET|PASSWORD|CREDENTIAL/i;

export function assertProviderEnv(ref: string, env: Source): void {
  const own = keyName(parseModelRef(ref).provider);
  for (const name of Object.keys(env)) {
    if (name !== own && CREDENTIAL_NAME.test(name)) {
      throw new ModelError(
        `${ref} must not be launched with ${name}: one vendor key per process`,
      );
    }
  }
  if (own !== undefined && (env[own] === undefined || env[own] === "")) {
    throw new ModelError(`${own} is not set; ${ref} needs it`);
  }
}

export function resolveReviewModel(
  pin: string | null | undefined,
  fallback: string,
): string {
  parseModelRef(fallback);
  if (pin === null || pin === undefined || pin === "") return fallback;
  if (pin.includes("/")) {
    parseModelRef(pin);
    return pin;
  }
  const legacy = `anthropic/${pin}`;
  return REGISTERED_MODELS.includes(legacy) ? legacy : fallback;
}

export type StepKind =
  | "pick"
  | "lens"
  | "dedup"
  | "grade"
  | "conflict"
  | "pool"
  | "verify"
  | "cards"
  | "comments";

export type StepRef = { kind: StepKind; id: string };

export type Thinking =
  | "off"
  | "minimal"
  | "low"
  | "medium"
  | "high"
  | "xhigh"
  | "max";

export type ModelChoice = {
  model: string;
  providerEnv: Record<string, string>;
  thinking?: Thinking;
};

export type ChooseModel = (step: StepRef) => ModelChoice;

export const TODAY_MODELS = {
  lens: "anthropic/claude-sonnet-5-5",
  back: "anthropic/claude-haiku-5-5",
  pick: "anthropic/claude-haiku-5-5",
} as const;

export const TODAY_EFFORT = { lens: "high", other: "medium" } as const;

export const CARDS_THINKING: Thinking = "low";

export function todayEffort(step: StepRef): Thinking {
  if (step.kind === "cards") return CARDS_THINKING;
  return step.kind === "lens" ? TODAY_EFFORT.lens : TODAY_EFFORT.other;
}

export const THINKING_LEVELS: readonly Thinking[] = [
  "off",
  "minimal",
  "low",
  "medium",
  "high",
  "xhigh",
  "max",
];

export function parseThinking(flag: string, value: string): Thinking {
  if (!THINKING_LEVELS.includes(value as Thinking)) {
    throw new ModelError(
      `${flag} must be one of ${THINKING_LEVELS.join(", ")}, got ${JSON.stringify(value)}`,
    );
  }
  return value as Thinking;
}

export type StepModel = { model: string; thinking: Thinking };

// Which model and effort each step runs on: by step kind, and by step id for
// the few steps that run on something else. A step id wins over its kind.
export type ModelConfig = {
  kinds: Partial<Record<StepKind, StepModel>>;
  steps?: Record<string, StepModel>;
};

export function chooseModels(env: Source, config: ModelConfig): ChooseModel {
  for (const { model } of [
    ...Object.values(config.kinds),
    ...Object.values(config.steps ?? {}),
  ])
    parseModelRef(model);
  return (step) => {
    const chosen = config.steps?.[step.id] ?? config.kinds[step.kind];
    if (chosen === undefined) {
      throw new ModelError(`no model is configured for ${step.kind} steps`);
    }
    return {
      model: chosen.model,
      providerEnv: providerEnv(chosen.model, env),
      thinking: chosen.thinking,
    };
  };
}
