import assert from "node:assert/strict";
import { test } from "node:test";
import {
  ModelError,
  chooseModels,
  REGISTERED_MODELS,
  assertProviderEnv,
  parseModelRef,
  parseThinking,
  providerEnv,
  resolveReviewModel,
} from "./models.ts";

const KEYS = {
  ANTHROPIC_API_KEY: "a",
  OPENAI_API_KEY: "o",
  GEMINI_API_KEY: "g",
};

test("registry covers the three vendors and never Fable", () => {
  for (const ref of [
    "anthropic/claude-sonnet-5-5",
    "anthropic/claude-haiku-5-5",
    "openai/gpt-6.2-sol",
    "openai/gpt-6-luna",
    "google/gemini-4-neon",
    "google/gemini-4-hydrogen",
  ]) {
    assert.ok(REGISTERED_MODELS.includes(ref), ref);
  }
  assert.equal(
    REGISTERED_MODELS.some((m) => m.includes("fable")),
    false,
  );
});

test("each provider maps to exactly its own key", () => {
  assert.deepEqual(providerEnv("anthropic/claude-sonnet-5-5", KEYS), {
    ANTHROPIC_API_KEY: "a",
  });
  assert.deepEqual(providerEnv("openai/gpt-6-luna", KEYS), {
    OPENAI_API_KEY: "o",
  });
  assert.deepEqual(providerEnv("google/gemini-4-neon", KEYS), {
    GEMINI_API_KEY: "g",
  });
  assert.deepEqual(providerEnv("faux/faux-1", {}), {});
});

test("unknown provider, unknown model, bad shape and missing key fail loudly", () => {
  assert.throws(() => parseModelRef("mistral/large"), /unknown provider/);
  assert.throws(() => parseModelRef("anthropic/claude-nope"), /unknown/);
  assert.throws(() => parseModelRef("claude-sonnet-5-5"), ModelError);
  assert.throws(() => parseModelRef("anthropic/"), ModelError);
  assert.throws(
    () => providerEnv("openai/gpt-6-luna", { ANTHROPIC_API_KEY: "a" }),
    /OPENAI_API_KEY is not set/,
  );
  assert.throws(
    () => providerEnv("openai/gpt-6-luna", { OPENAI_API_KEY: "" }),
    /OPENAI_API_KEY is not set/,
  );
});

test("a process may hold only its own vendor's key", () => {
  assertProviderEnv("openai/gpt-6-luna", { OPENAI_API_KEY: "o", FOO: "x" });
  assert.throws(
    () => assertProviderEnv("openai/gpt-6-luna", KEYS),
    /one vendor key per process/,
  );
  assert.throws(
    () =>
      assertProviderEnv("openai/gpt-6-luna", {
        OPENAI_API_KEY: "o",
        GEMINI_API_KEY: "g",
      }),
    /GEMINI_API_KEY/,
  );
  for (const name of ["GOOGLE_API_KEY", "ANTHROPIC_OAUTH_TOKEN", "GH_TOKEN"])
    assert.throws(
      () =>
        assertProviderEnv("openai/gpt-6-luna", {
          OPENAI_API_KEY: "o",
          [name]: "x",
        }),
      new RegExp(name),
    );
  assert.throws(
    () => assertProviderEnv("openai/gpt-6-luna", {}),
    /OPENAI_API_KEY is not set/,
  );
  assert.throws(
    () => assertProviderEnv("faux/faux-1", { ANTHROPIC_API_KEY: "a" }),
    /one vendor key/,
  );
});

test("review_model pins: provider/model honored, legacy claude ids honored, others fall back", () => {
  const fallback = "anthropic/claude-sonnet-5-5";
  assert.equal(resolveReviewModel(null, fallback), fallback);
  assert.equal(resolveReviewModel(undefined, fallback), fallback);
  assert.equal(
    resolveReviewModel("openai/gpt-6.2-sol", fallback),
    "openai/gpt-6.2-sol",
  );
  assert.equal(
    resolveReviewModel("google/gemini-4-hydrogen", fallback),
    "google/gemini-4-hydrogen",
  );
  assert.equal(
    resolveReviewModel("claude-opus-5-5", fallback),
    "anthropic/claude-opus-5-5",
  );
  assert.equal(resolveReviewModel("claude-retired-9", fallback), fallback);
  assert.equal(resolveReviewModel("composer-2", fallback), fallback);
  assert.throws(() => resolveReviewModel("mistral/large", fallback), /unknown/);
  assert.throws(() => resolveReviewModel("openai/gpt-0", fallback), /unknown/);
});

function lensAndBack(lens: string, back: string) {
  return {
    kinds: {
      lens: { model: lens, thinking: "high" },
      dedup: { model: back, thinking: "medium" },
    },
  } as const;
}

test("a step on another vendor gets only that vendor's key", () => {
  const choose = chooseModels(
    { ...KEYS, PR_BOT_API_KEY: "secret" },
    lensAndBack("openai/gpt-6.2-sol", "google/gemini-4-neon"),
  );
  assert.deepEqual(choose({ kind: "lens", id: "x" }).providerEnv, {
    OPENAI_API_KEY: "o",
  });
  assert.deepEqual(choose({ kind: "dedup", id: "x" }).providerEnv, {
    GEMINI_API_KEY: "g",
  });
});

test("an unregistered model fails before any step, a missing key when the step runs", () => {
  const haiku = "anthropic/claude-haiku-5-5";
  assert.throws(
    () => chooseModels(KEYS, lensAndBack("acme/m", haiku)),
    ModelError,
  );
  assert.throws(
    () => chooseModels(KEYS, lensAndBack("openai/gpt-5", haiku)),
    /unknown openai model/,
  );
  assert.throws(
    () =>
      chooseModels({}, lensAndBack(haiku, haiku))({ kind: "lens", id: "x" }),
    /ANTHROPIC_API_KEY is not set/,
  );
});

test("parseThinking accepts pi's levels and names the flag on a bad one", () => {
  for (const level of [
    "off",
    "minimal",
    "low",
    "medium",
    "high",
    "xhigh",
    "max",
  ])
    assert.equal(parseThinking("--lens-thinking", level), level);
  assert.throws(
    () => parseThinking("--lens-thinking", "extreme"),
    /--lens-thinking must be one of off, minimal.*"extreme"/,
  );
});

test("a step id override wins over its kind, and a kind with no model fails when its step runs", () => {
  const choose = chooseModels(KEYS, {
    kinds: { lens: { model: "anthropic/claude-sonnet-5-5", thinking: "high" } },
    steps: {
      cursor_review: { model: "openai/gpt-6.2-sol", thinking: "xhigh" },
    },
  });
  assert.deepEqual(choose({ kind: "lens", id: "cursor_review" }), {
    model: "openai/gpt-6.2-sol",
    providerEnv: { OPENAI_API_KEY: "o" },
    thinking: "xhigh",
  });
  assert.equal(
    choose({ kind: "lens", id: "review-retries" }).model,
    "anthropic/claude-sonnet-5-5",
  );
  assert.throws(
    () => choose({ kind: "verify", id: "verify_finding-0" }),
    /no model is configured for verify steps/,
  );
  assert.throws(
    () =>
      chooseModels(KEYS, {
        kinds: {},
        steps: { x: { model: "openai/gpt-0", thinking: "high" } },
      }),
    /unknown openai model/,
  );
});
