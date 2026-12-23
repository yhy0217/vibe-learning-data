import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import {
  DECISIONS_ENDPOINT,
  type DecisionRequest,
  DecisionFailed,
  type FetchFn,
  createDecisionClient,
} from "./decisions.ts";
import { promptHash } from "./findings.ts";

const fixture = (name: string) =>
  readFileSync(
    new URL(`../fixtures/decisions/${name}`, import.meta.url),
    "utf8",
  );

const request: DecisionRequest = {
  input: [{ type: "text", text: "DRAFT REVIEW COMMENT:\nx\n" }],
  questions: {
    verbose: {
      type: "noul",
      instructions: "Could this be shorter?",
      criteria: { true_description: "yes", false_description: "no" },
    },
    concise: {
      type: "noul",
      instructions: "Is it concise?",
    },
  },
};
const trace = { run_id: "run-1", lens: "skill_picker" };

type Call = { url: string; headers: Record<string, string>; body: string };

function scripted(responses: ({ status: number; body: string } | Error)[]) {
  const calls: Call[] = [];
  const fetchFn: FetchFn = async (url, init) => {
    calls.push({ url, headers: init.headers, body: init.body });
    const next = responses[calls.length - 1];
    if (next === undefined) throw new Error("unscripted call");
    if (next instanceof Error) throw next;
    return { status: next.status, text: async () => next.body };
  };
  return { calls, fetchFn };
}

test("posts the Python caller's request shape and parses the answers", async () => {
  const { calls, fetchFn } = scripted([
    { status: 200, body: fixture("answers-ok.json") },
  ]);
  const decide = createDecisionClient({ apiKey: "k", fetchFn });
  const result = await decide(request, trace);

  assert.equal(calls.length, 1);
  assert.equal(calls[0].url, DECISIONS_ENDPOINT);
  assert.deepEqual(calls[0].headers, {
    "Content-Type": "application/json",
    "x-goog-api-key": "k",
  });
  assert.deepEqual(JSON.parse(calls[0].body), {
    model: "gemini-decision-1",
    input: request.input,
    questions: request.questions,
  });
  assert.deepEqual(result.answers, {
    verbose: { type: "noul", probability: 0.2 },
    concise: { type: "noul", probability: 0.8 },
  });
  assert.equal(result.inputTokens, 650);
  assert.deepEqual(result.engine_trace, {
    run_id: "run-1",
    lens: "skill_picker",
    model: "google/gemini-decision-1",
    prompt_hash: promptHash(calls[0].body),
  });
});

test("the key never appears in the trace or in errors", async () => {
  const { fetchFn } = scripted([
    { status: 200, body: fixture("answers-ok.json") },
    { status: 403, body: "{}" },
  ]);
  const decide = createDecisionClient({ apiKey: "secret-key", fetchFn });
  const ok = await decide(request, trace);
  assert.doesNotMatch(JSON.stringify(ok), /secret-key/);
  await assert.rejects(decide(request, trace), (e: unknown) => {
    assert.ok(e instanceof DecisionFailed);
    assert.equal(e.reason, "key_rejected");
    assert.doesNotMatch(e.message, /secret-key/);
    return true;
  });
});

test("retries once on a 500 then succeeds, and gives up after two attempts", async () => {
  const retried = scripted([
    { status: 500, body: fixture("error-500.json") },
    { status: 200, body: fixture("answers-ok.json") },
  ]);
  const ok = await createDecisionClient({
    apiKey: "k",
    fetchFn: retried.fetchFn,
  })(request, trace);
  assert.equal(retried.calls.length, 2);
  assert.equal(ok.answers.verbose.type, "noul");

  const failing = scripted([
    { status: 429, body: "{}" },
    { status: 503, body: "{}" },
  ]);
  await assert.rejects(
    createDecisionClient({ apiKey: "k", fetchFn: failing.fetchFn })(
      request,
      trace,
    ),
    { reason: "error" },
  );
  assert.equal(failing.calls.length, 2);
});

test("a timeout is retried once and then reported as a timeout", async () => {
  const timeout = Object.assign(new Error("t"), { name: "TimeoutError" });
  const { calls, fetchFn } = scripted([timeout, timeout]);
  await assert.rejects(
    createDecisionClient({ apiKey: "k", fetchFn })(request, trace),
    { reason: "timeout" },
  );
  assert.equal(calls.length, 2);
});

test("a body that times out after the headers is retried and reported as a timeout", async () => {
  let calls = 0;
  const stalled: FetchFn = async () => {
    calls++;
    return {
      status: 200,
      text: () =>
        Promise.reject(Object.assign(new Error("t"), { name: "TimeoutError" })),
    };
  };
  await assert.rejects(
    createDecisionClient({ apiKey: "k", fetchFn: stalled })(request, trace),
    { reason: "timeout" },
  );
  assert.equal(calls, 2);
});

test("a real 5 s deadline aborts a hung request", async () => {
  const hung: FetchFn = (_url, init) =>
    new Promise((_resolve, reject) => {
      init.signal.addEventListener("abort", () => reject(init.signal.reason));
    });
  await assert.rejects(
    createDecisionClient({ apiKey: "k", fetchFn: hung, timeoutMs: 20 })(
      request,
      trace,
    ),
    { reason: "timeout" },
  );
});

test("blocked content, bad requests and malformed answers are loud, not retried", async () => {
  const cases: [number, string, string][] = [
    [200, fixture("answers-blocked.json"), "blocked"],
    [400, fixture("error-400-safety.json"), "blocked"],
    [400, "{}", "bad_request"],
    [200, fixture("answers-missing.json"), "malformed_response"],
    [200, "not json", "malformed_response"],
    [
      200,
      JSON.stringify({ answers: { verbose: { type: "noul", noul: 1.5 } } }),
      "malformed_response",
    ],
  ];
  for (const [status, body, reason] of cases) {
    const { calls, fetchFn } = scripted([{ status, body }]);
    await assert.rejects(
      createDecisionClient({ apiKey: "k", fetchFn })(request, trace),
      { reason },
      `${status} ${body.slice(0, 30)}`,
    );
    assert.equal(calls.length, 1);
  }
});

test("refuses an empty key, no questions and a bad question id", async () => {
  assert.throws(() => createDecisionClient({ apiKey: "" }), {
    reason: "no_key",
  });
  const { fetchFn } = scripted([]);
  const decide = createDecisionClient({ apiKey: "k", fetchFn });
  await assert.rejects(decide({ input: [], questions: {} }, trace), {
    reason: "bad_request",
  });
  await assert.rejects(
    decide(
      { input: [], questions: { "bad id": request.questions.verbose } },
      trace,
    ),
    { reason: "bad_request" },
  );
});
