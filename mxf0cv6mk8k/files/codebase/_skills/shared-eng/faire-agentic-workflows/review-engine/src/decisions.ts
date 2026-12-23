import { type EngineTrace, promptHash } from "./findings.ts";

export const DECISIONS_ENDPOINT =
  "https://generativelanguage.googleapis.com/v1beta/decisions";
export const DECISION_MODEL = "gemini-decision-1";
const REQUEST_TIMEOUT_MS = 5_000;
const MAX_ATTEMPTS = 2;
const BLOCK_CODES = new Set([
  "safety",
  "prohibited_content",
  "blocklist",
  "image_safety",
  "content_blocked",
]);
const QUESTION_ID = /^[A-Za-z0-9_-]{1,64}$/;

export type InputBlock = { type: "text"; text: string };

export type Question = {
  type: "noul";
  instructions: string;
  criteria?: { true_description: string; false_description: string };
};

export type Answer = { type: "noul"; probability: number };

export type DecisionRequest = {
  input: InputBlock[];
  questions: Record<string, Question>;
};

export type DecisionResult = {
  answers: Record<string, Answer>;
  inputTokens: number;
  latencyMs: number;
  engine_trace: EngineTrace;
};

export class DecisionFailed extends Error {
  readonly reason: string;

  constructor(reason: string, detail: string) {
    super(`decision call failed (${reason}): ${detail}`);
    this.name = "DecisionFailed";
    this.reason = reason;
  }
}

export type DecisionClient = (
  request: DecisionRequest,
  trace: { run_id: string; lens: string },
) => Promise<DecisionResult>;

export type FetchFn = (
  url: string,
  init: {
    method: "POST";
    headers: Record<string, string>;
    body: string;
    signal: AbortSignal;
  },
) => Promise<{ status: number; text(): Promise<string> }>;

export type DecisionClientOptions = {
  apiKey: string;
  fetchFn?: FetchFn;
  timeoutMs?: number;
};

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function parseAnswer(id: string, entry: unknown): Answer {
  if (!isRecord(entry))
    throw new DecisionFailed("malformed_response", `missing answer for ${id}`);
  const probability = entry.noul;
  if (
    typeof probability !== "number" ||
    !Number.isFinite(probability) ||
    probability < 0 ||
    probability > 1
  )
    throw new DecisionFailed("malformed_response", `invalid noul for ${id}`);
  return { type: "noul", probability };
}

function validateRequest(request: DecisionRequest): void {
  const ids = Object.keys(request.questions);
  if (ids.length === 0) throw new DecisionFailed("bad_request", "no questions");
  for (const id of ids) {
    if (!QUESTION_ID.test(id))
      throw new DecisionFailed("bad_request", `invalid question id ${id}`);
  }
}

function parseSuccess(
  body: string,
  request: DecisionRequest,
): { answers: Record<string, Answer>; inputTokens: number } {
  let payload: unknown;
  try {
    payload = JSON.parse(body);
  } catch {
    throw new DecisionFailed("malformed_response", "invalid JSON");
  }
  if (!isRecord(payload))
    throw new DecisionFailed("malformed_response", "response is not an object");
  const feedback = payload.prompt_feedback;
  if (
    isRecord(feedback) &&
    typeof feedback.block_reason === "string" &&
    feedback.block_reason.trim() !== ""
  )
    throw new DecisionFailed("blocked", feedback.block_reason.trim());
  if (!isRecord(payload.answers))
    throw new DecisionFailed("malformed_response", "missing answers");
  const answers: Record<string, Answer> = {};
  for (const id of Object.keys(request.questions)) {
    answers[id] = parseAnswer(id, payload.answers[id]);
  }
  const tokens = isRecord(payload.usage)
    ? payload.usage.total_input_tokens
    : undefined;
  return {
    answers,
    inputTokens:
      typeof tokens === "number" && Number.isInteger(tokens) && tokens >= 0
        ? tokens
        : 0,
  };
}

function errorCode(body: string): string {
  try {
    const parsed: unknown = JSON.parse(body);
    if (isRecord(parsed) && isRecord(parsed.error)) {
      return String(parsed.error.code ?? parsed.error.status ?? "");
    }
  } catch {
    return "";
  }
  return "";
}

export function createDecisionClient(
  options: DecisionClientOptions,
): DecisionClient {
  if (options.apiKey === "")
    throw new DecisionFailed("no_key", "GEMINI_API_KEY is not set");
  const doFetch: FetchFn = options.fetchFn ?? ((url, init) => fetch(url, init));
  const timeoutMs = options.timeoutMs ?? REQUEST_TIMEOUT_MS;

  return async (request, trace) => {
    validateRequest(request);
    const body = JSON.stringify({
      model: DECISION_MODEL,
      input: request.input,
      questions: request.questions,
    });
    const headers = {
      "Content-Type": "application/json",
      "x-goog-api-key": options.apiKey,
    };
    let last = new DecisionFailed("error", "no attempt made");
    for (let attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
      const started = Date.now();
      let response: { status: number; text(): Promise<string> };
      let text: string;
      try {
        response = await doFetch(DECISIONS_ENDPOINT, {
          method: "POST",
          headers,
          body,
          signal: AbortSignal.timeout(timeoutMs),
        });
        text = await response.text();
      } catch (error) {
        const name = error instanceof Error ? error.name : "";
        last =
          name === "TimeoutError" || name === "AbortError"
            ? new DecisionFailed("timeout", `no answer in ${timeoutMs} ms`)
            : new DecisionFailed("network_error", name || "fetch failed");
        continue;
      }
      if (response.status === 200) {
        return {
          ...parseSuccess(text, request),
          latencyMs: Date.now() - started,
          engine_trace: {
            run_id: trace.run_id,
            lens: trace.lens,
            model: `google/${DECISION_MODEL}`,
            prompt_hash: promptHash(body),
          },
        };
      }
      if (response.status === 401 || response.status === 403)
        throw new DecisionFailed("key_rejected", `HTTP ${response.status}`);
      const code = errorCode(text);
      if (response.status === 400)
        throw new DecisionFailed(
          BLOCK_CODES.has(code.toLowerCase()) ? "blocked" : "bad_request",
          code || "HTTP 400",
        );
      if (response.status !== 429 && response.status < 500)
        throw new DecisionFailed("error", `HTTP ${response.status} ${code}`);
      last = new DecisionFailed(
        response.status === 429 ? "throttled" : "error",
        `HTTP ${response.status} ${code}`,
      );
    }
    throw last;
  };
}
