import { appendFileSync, readFileSync } from "node:fs";
import type { ExtensionAPI } from "@earendil-works/pi-coding-agent";
import {
  fauxAssistantMessage,
  fauxProvider,
  fauxText,
  fauxToolCall,
} from "@earendil-works/pi-ai";

type ToolCall = { name: string; args: Record<string, unknown> };
type Turn =
  | ToolCall[]
  | { text: string }
  | { sleepMs: number }
  | { error: string };

// An argument written as {"$file": "<path>"} becomes that file's text when the
// turn is answered, so a scripted step can pass on what an earlier step wrote.
function resolveArgs(value: unknown): unknown {
  if (Array.isArray(value)) return value.map(resolveArgs);
  if (typeof value !== "object" || value === null) return value;
  const record = value as Record<string, unknown>;
  if (typeof record.$file === "string")
    return readFileSync(record.$file, "utf8");
  return Object.fromEntries(
    Object.entries(record).map(([k, v]) => [k, resolveArgs(v)]),
  );
}

export default function fauxReviewer(pi: ExtensionAPI): void {
  const turns = JSON.parse(
    readFileSync(process.env.FAUX_SCRIPT ?? "", "utf8"),
  ) as Turn[];
  const capture = process.env.FAUX_CAPTURE ?? "";
  const faux = fauxProvider({ provider: "faux", models: [{ id: "faux-1" }] });
  pi.registerProvider(faux.provider as never);
  faux.setResponses(
    turns.map((turn) => async (context: unknown) => {
      appendFileSync(
        capture,
        `${JSON.stringify({ context, env: Object.keys(process.env).sort(), cwd: process.cwd() })}\n`,
      );
      if ("sleepMs" in turn) {
        await new Promise((done) => setTimeout(done, turn.sleepMs));
        return fauxAssistantMessage(fauxText("Slept."));
      }
      if ("error" in turn)
        return fauxAssistantMessage([], {
          stopReason: "error",
          errorMessage: turn.error,
        });
      if (!Array.isArray(turn))
        return fauxAssistantMessage(fauxText(turn.text));
      return fauxAssistantMessage(
        turn.map((c) =>
          fauxToolCall(c.name, resolveArgs(c.args) as Record<string, unknown>),
        ),
      );
    }),
  );
}
